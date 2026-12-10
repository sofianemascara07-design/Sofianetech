package dz.autopro.cockpitstudio

import org.jf.dexlib2.DexFileFactory
import org.jf.dexlib2.Opcode
import org.jf.dexlib2.iface.Field
import org.jf.dexlib2.iface.instruction.Instruction
import org.jf.dexlib2.iface.instruction.formats.Instruction21c
import org.jf.dexlib2.iface.instruction.formats.Instruction31c
import org.jf.dexlib2.iface.reference.StringReference
import org.jf.dexlib2.iface.value.EncodedValue
import org.jf.dexlib2.iface.value.StringEncodedValue
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction21c
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction31c
import org.jf.dexlib2.immutable.reference.ImmutableStringReference
import org.jf.dexlib2.immutable.value.ImmutableStringEncodedValue
import org.jf.dexlib2.rewriter.DexRewriter
import org.jf.dexlib2.rewriter.FieldRewriter
import org.jf.dexlib2.rewriter.InstructionRewriter
import org.jf.dexlib2.rewriter.Rewriter
import org.jf.dexlib2.rewriter.RewriterModule
import org.jf.dexlib2.rewriter.Rewriters
import org.jf.dexlib2.writer.io.FileDataStore
import org.jf.dexlib2.writer.pool.DexPool
import java.io.File

data class DexTranslateResult(
    val modified: Boolean,
    val totalDexStringsScanned: Int,
    val translatedCount: Int,
    val translatedItems: List<String> = emptyList()
)

object DexBinaryTranslator {

    private fun shouldSkipDexLiteral(value: String): Boolean {
        val trimmed = value.trim()
        if (RegexParityGuard.shouldSkip(trimmed)) return true
        if (trimmed.length > 2000) return true
        if (trimmed.startsWith("L") && trimmed.endsWith(";")) return true
        if (trimmed.startsWith("^") || trimmed.contains("(?")) return true
        val upper = trimmed.uppercase()
        if (upper.startsWith("SELECT ") || upper.startsWith("INSERT ") || upper.startsWith("CREATE TABLE") || upper.startsWith("UPDATE ")) {
            return true
        }
        return false
    }

    private fun translateSafe(original: String, dict: DictionaryRepository, lang: TargetLang): String? {
        if (shouldSkipDexLiteral(original)) return null
        val translated = dict.translate(original, lang) ?: return null
        if (translated == original) return null
        return if (RegexParityGuard.verifyParity(original, translated).first) translated else null
    }

    fun collectUntranslatedCjk(
        inputDexFile: File,
        dict: DictionaryRepository,
        lang: TargetLang,
        outSet: LinkedHashSet<String>
    ) {
        runCatching {
            val dex = DexFileFactory.loadDexFile(inputDexFile, null)
            for (cls in dex.classes) {
                for (field in cls.fields) {
                    val initVal = field.initialValue
                    if (initVal is StringEncodedValue) {
                        val s = initVal.value
                        if (!shouldSkipDexLiteral(s) && dict.translate(s, lang) == null) {
                            outSet.add(s)
                        }
                    }
                }
                for (method in cls.methods) {
                    val impl = method.implementation ?: continue
                    for (ins in impl.instructions) {
                        if ((ins is Instruction21c && ins.opcode == Opcode.CONST_STRING) ||
                            (ins is Instruction31c && ins.opcode == Opcode.CONST_STRING_JUMBO)
                        ) {
                            val ref = when (ins) {
                                is Instruction21c -> ins.reference as? StringReference
                                is Instruction31c -> ins.reference as? StringReference
                                else -> null
                            } ?: continue
                            val s = ref.string
                            if (!shouldSkipDexLiteral(s) && dict.translate(s, lang) == null) {
                                outSet.add(s)
                            }
                        }
                    }
                }
            }
        }
    }

    fun translateDexFile(
        inputDexFile: File,
        outputDexFile: File,
        dict: DictionaryRepository,
        lang: TargetLang
    ): DexTranslateResult {
        val dex = runCatching { DexFileFactory.loadDexFile(inputDexFile, null) }.getOrNull()
            ?: return DexTranslateResult(modified = false, totalDexStringsScanned = 0, translatedCount = 0)

        var scanned = 0
        val translatedItems = ArrayList<String>()
        val translationCache = HashMap<String, String?>(256)

        fun cachedTranslate(raw: String): String? {
            if (translationCache.containsKey(raw)) return translationCache[raw]
            val tr = translateSafe(raw, dict, lang)
            translationCache[raw] = tr
            return tr
        }

        for (cls in dex.classes) {
            for (field in cls.fields) {
                val initVal = field.initialValue
                if (initVal is StringEncodedValue) {
                    val s = initVal.value
                    if (!shouldSkipDexLiteral(s)) {
                        scanned++
                        val tr = cachedTranslate(s)
                        if (tr != null) {
                            translatedItems.add("field:${cls.type}->${field.name}: $s -> $tr")
                        }
                    }
                }
            }
            for (method in cls.methods) {
                val impl = method.implementation ?: continue
                for (ins in impl.instructions) {
                    if ((ins is Instruction21c && ins.opcode == Opcode.CONST_STRING) ||
                        (ins is Instruction31c && ins.opcode == Opcode.CONST_STRING_JUMBO)
                    ) {
                        val ref = when (ins) {
                            is Instruction21c -> ins.reference as? StringReference
                            is Instruction31c -> ins.reference as? StringReference
                            else -> null
                        } ?: continue
                        val s = ref.string
                        if (!shouldSkipDexLiteral(s)) {
                            scanned++
                            val tr = cachedTranslate(s)
                            if (tr != null) {
                                translatedItems.add("const-string:${cls.type}->${method.name}: $s -> $tr")
                            }
                        }
                    }
                }
            }
        }

        if (translatedItems.isEmpty()) {
            return DexTranslateResult(modified = false, totalDexStringsScanned = scanned, translatedCount = 0)
        }

        val written = runCatching {
            val rewriter = DexRewriter(object : RewriterModule() {
                override fun getInstructionRewriter(rewriters: Rewriters): Rewriter<Instruction> {
                    return object : InstructionRewriter(rewriters) {
                        override fun rewrite(instruction: Instruction): Instruction {
                            if (instruction is Instruction21c && instruction.opcode == Opcode.CONST_STRING) {
                                val ref = instruction.reference as? StringReference
                                val tr = ref?.let { cachedTranslate(it.string) }
                                if (tr != null) {
                                    return ImmutableInstruction21c(
                                        Opcode.CONST_STRING,
                                        instruction.registerA,
                                        ImmutableStringReference(tr)
                                    )
                                }
                            } else if (instruction is Instruction31c && instruction.opcode == Opcode.CONST_STRING_JUMBO) {
                                val ref = instruction.reference as? StringReference
                                val tr = ref?.let { cachedTranslate(it.string) }
                                if (tr != null) {
                                    return ImmutableInstruction31c(
                                        Opcode.CONST_STRING_JUMBO,
                                        instruction.registerA,
                                        ImmutableStringReference(tr)
                                    )
                                }
                            }
                            return super.rewrite(instruction)
                        }
                    }
                }

                override fun getFieldRewriter(rewriters: Rewriters): Rewriter<Field> {
                    return object : FieldRewriter(rewriters) {
                        override fun rewrite(field: Field): Field {
                            val rewritten = super.rewrite(field)
                            val initVal = rewritten.initialValue
                            if (initVal is StringEncodedValue) {
                                val tr = cachedTranslate(initVal.value)
                                if (tr != null) {
                                    return object : Field by rewritten {
                                        override fun getInitialValue(): EncodedValue = ImmutableStringEncodedValue(tr)
                                    }
                                }
                            }
                            return rewritten
                        }
                    }
                }
            })

            val rewrittenDex = rewriter.dexFileRewriter.rewrite(dex)
            val pool = DexPool(rewrittenDex.opcodes)
            for (cls in rewrittenDex.classes) {
                pool.internClass(cls)
            }
            if (outputDexFile.exists()) outputDexFile.delete()
            pool.writeTo(FileDataStore(outputDexFile))
            outputDexFile.exists() && outputDexFile.length() > 0L
        }.getOrDefault(false)

        if (!written) {
            return DexTranslateResult(modified = false, totalDexStringsScanned = scanned, translatedCount = 0)
        }
        return DexTranslateResult(
            modified = true,
            totalDexStringsScanned = scanned,
            translatedCount = translatedItems.size,
            translatedItems = translatedItems
        )
    }
}
