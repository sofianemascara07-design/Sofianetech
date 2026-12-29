package dz.autoprodz.launcher

import java.util.Locale

enum class DtcSeverity(val code: String) {
    WATCH("a"),
    URGENT("u"),
    UNKNOWN("?")
}

data class DtcEntry(
    val code: String,
    val labelFr: String,
    val labelAr: String,
    val labelEn: String,
    val severity: DtcSeverity
) {
    fun label(lang: String = "fr"): String = when (lang.lowercase(Locale.US)) {
        "ar" -> labelAr
        "en" -> labelEn
        else -> labelFr
    }
}

/**
 * Dictionnaire des 91 codes défaut OBD-II génériques (SAE J2012 / ISO 15031-6).
 *
 * Règle stricte : les codes propres aux constructeurs (P1xxx, P2xxx, P3xxx, B/C/U 1-3)
 * ne sont volontairement PAS traduits ici afin de ne jamais inventer un intitulé erroné.
 * Mode lecture seule strict : aucune fonction d'effacement (Mode 04) ni d'écriture ECU.
 */
object DtcDictionary {

    private val GENERIC_CODE_REGEX = Regex("^[PBCU]0[0-9A-F]{3}$")
    private val MAKER_SPECIFIC_REGEX = Regex("^[PBCU][1-3][0-9A-F]{0,3}$")

    private fun entry(
        code: String,
        sev: DtcSeverity,
        fr: String,
        ar: String,
        en: String
    ): Pair<String, DtcEntry> = code to DtcEntry(code, fr, ar, en, sev)

    private val dtcMap: Map<String, DtcEntry> = linkedMapOf(
        // --- Groupe P0 : moteur / dépollution (générique, toutes marques) ---
        entry(
            "P0100", DtcSeverity.WATCH,
            "Débitmètre d'air : signal incohérent",
            "حساس تدفق الهواء (MAF): إشارة غير منتظمة",
            "Mass air flow sensor: erratic signal"
        ),
        entry(
            "P0101", DtcSeverity.WATCH,
            "Débitmètre d'air : plage ou performance",
            "حساس تدفق الهواء (MAF): خارج النطاق أو ضعف الأداء",
            "Mass air flow sensor: range or performance"
        ),
        entry(
            "P0102", DtcSeverity.WATCH,
            "Débitmètre d'air : signal faible",
            "حساس تدفق الهواء (MAF): إشارة منخفضة",
            "Mass air flow sensor: low input"
        ),
        entry(
            "P0103", DtcSeverity.WATCH,
            "Débitmètre d'air : signal élevé",
            "حساس تدفق الهواء (MAF): إشارة مرتفعة",
            "Mass air flow sensor: high input"
        ),
        entry(
            "P0110", DtcSeverity.WATCH,
            "Capteur de température d'air admission : signal incohérent",
            "حساس حرارة هواء السحب (IAT): إشارة غير منتظمة",
            "Intake air temperature sensor: erratic signal"
        ),
        entry(
            "P0115", DtcSeverity.WATCH,
            "Capteur de température liquide de refroidissement : signal incohérent",
            "حساس حرارة سائل التبريد: إشارة غير منتظمة",
            "Engine coolant temperature sensor: erratic signal"
        ),
        entry(
            "P0116", DtcSeverity.WATCH,
            "Capteur de température liquide : plage ou performance",
            "حساس حرارة سائل التبريد: خارج النطاق أو ضعف الأداء",
            "Engine coolant temperature sensor: range or performance"
        ),
        entry(
            "P0117", DtcSeverity.WATCH,
            "Capteur de température liquide : signal faible",
            "حساس حرارة سائل التبريد: إشارة منخفضة",
            "Engine coolant temperature sensor: low input"
        ),
        entry(
            "P0118", DtcSeverity.WATCH,
            "Capteur de température liquide : signal élevé",
            "حساس حرارة سائل التبريد: إشارة مرتفعة",
            "Engine coolant temperature sensor: high input"
        ),
        entry(
            "P0120", DtcSeverity.WATCH,
            "Capteur de position papillon/pédale : signal incohérent",
            "حساس وضع الخانق/الدواسة (TPS): إشارة غير منتظمة",
            "Throttle/pedal position sensor: erratic signal"
        ),
        entry(
            "P0125", DtcSeverity.WATCH,
            "Température insuffisante pour la correction de richesse",
            "حرارة غير كافية لتنظيم خليط الوقود",
            "Insufficient coolant temp for closed-loop fuel control"
        ),
        entry(
            "P0128", DtcSeverity.WATCH,
            "Thermostat : température en dessous du seuil régulé",
            "الثرموستات: حرارة المحرك أقل من المعدل المنظم",
            "Coolant thermostat: temperature below regulating threshold"
        ),
        entry(
            "P0130", DtcSeverity.WATCH,
            "Sonde à oxygène (ligne 1, capteur 1) : signal incohérent",
            "حساس الأكسجين (الصف 1، الحساس 1): إشارة غير منتظمة",
            "Oxygen sensor (bank 1, sensor 1): erratic signal"
        ),
        entry(
            "P0133", DtcSeverity.WATCH,
            "Sonde à oxygène (ligne 1, capteur 1) : réponse lente",
            "حساس الأكسجين (الصف 1، الحساس 1): استجابة بطيئة",
            "Oxygen sensor (bank 1, sensor 1): slow response"
        ),
        entry(
            "P0135", DtcSeverity.WATCH,
            "Sonde à oxygène (ligne 1, capteur 1) : chauffage défectueux",
            "حساس الأكسجين (الصف 1، الحساس 1): عطل في السخان",
            "Oxygen sensor (bank 1, sensor 1): heater circuit malfunction"
        ),
        entry(
            "P0140", DtcSeverity.WATCH,
            "Sonde à oxygène (ligne 1, capteur 2) : pas d'activité",
            "حساس الأكسجين (الصف 1، الحساس 2): لا يوجد نشاط",
            "Oxygen sensor (bank 1, sensor 2): no activity detected"
        ),
        entry(
            "P0141", DtcSeverity.WATCH,
            "Sonde à oxygène (ligne 1, capteur 2) : chauffage défectueux",
            "حساس الأكسجين (الصف 1، الحساس 2): عطل في السخان",
            "Oxygen sensor (bank 1, sensor 2): heater circuit malfunction"
        ),
        entry(
            "P0171", DtcSeverity.WATCH,
            "Mélange trop pauvre (ligne 1)",
            "خليط الوقود فقير جداً (الصف 1)",
            "System too lean (bank 1)"
        ),
        entry(
            "P0172", DtcSeverity.WATCH,
            "Mélange trop riche (ligne 1)",
            "خليط الوقود غني جداً (الصف 1)",
            "System too rich (bank 1)"
        ),
        entry(
            "P0174", DtcSeverity.WATCH,
            "Mélange trop pauvre (ligne 2)",
            "خليط الوقود فقير جداً (الصف 2)",
            "System too lean (bank 2)"
        ),
        entry(
            "P0175", DtcSeverity.WATCH,
            "Mélange trop riche (ligne 2)",
            "خليط الوقود غني جداً (الصف 2)",
            "System too rich (bank 2)"
        ),
        entry(
            "P0200", DtcSeverity.WATCH,
            "Circuit injecteur : défaut général",
            "دائرة البخاخات: عطل عام",
            "Injector circuit: general malfunction"
        ),
        entry(
            "P0201", DtcSeverity.WATCH,
            "Circuit injecteur cylindre 1 : défaut",
            "دائرة بخاخ الأسطوانة 1: عطل",
            "Injector circuit malfunction: cylinder 1"
        ),
        entry(
            "P0202", DtcSeverity.WATCH,
            "Circuit injecteur cylindre 2 : défaut",
            "دائرة بخاخ الأسطوانة 2: عطل",
            "Injector circuit malfunction: cylinder 2"
        ),
        entry(
            "P0203", DtcSeverity.WATCH,
            "Circuit injecteur cylindre 3 : défaut",
            "دائرة بخاخ الأسطوانة 3: عطل",
            "Injector circuit malfunction: cylinder 3"
        ),
        entry(
            "P0204", DtcSeverity.WATCH,
            "Circuit injecteur cylindre 4 : défaut",
            "دائرة بخاخ الأسطوانة 4: عطل",
            "Injector circuit malfunction: cylinder 4"
        ),
        entry(
            "P0217", DtcSeverity.URGENT,
            "Surchauffe moteur",
            "ارتفاع مفرط في حرارة المحرك",
            "Engine overtemperature condition"
        ),
        entry(
            "P0219", DtcSeverity.URGENT,
            "Survitesse moteur",
            "تجاوز الحد الأقصى لدوران المحرك",
            "Engine overspeed condition"
        ),
        entry(
            "P0230", DtcSeverity.WATCH,
            "Circuit de la pompe à carburant : défaut",
            "دائرة مضخة الوقود: عطل",
            "Fuel pump primary circuit malfunction"
        ),
        entry(
            "P0261", DtcSeverity.WATCH,
            "Injecteur cylindre 1 : circuit bas",
            "بخاخ الأسطوانة 1: دائرة منخفضة الجهد",
            "Cylinder 1 injector circuit low"
        ),
        entry(
            "P0262", DtcSeverity.WATCH,
            "Injecteur cylindre 1 : circuit haut",
            "بخاخ الأسطوانة 1: دائرة مرتفعة الجهد",
            "Cylinder 1 injector circuit high"
        ),
        entry(
            "P0300", DtcSeverity.URGENT,
            "Ratés d'allumage détectés, plusieurs cylindres ou aléatoires",
            "تقطيع في الإشعال: عدة أسطوانات أو عشوائي",
            "Random or multiple cylinder misfire detected"
        ),
        entry(
            "P0301", DtcSeverity.URGENT,
            "Raté d'allumage cylindre 1",
            "تقطيع إشعال في الأسطوانة 1",
            "Cylinder 1 misfire detected"
        ),
        entry(
            "P0302", DtcSeverity.URGENT,
            "Raté d'allumage cylindre 2",
            "تقطيع إشعال في الأسطوانة 2",
            "Cylinder 2 misfire detected"
        ),
        entry(
            "P0303", DtcSeverity.URGENT,
            "Raté d'allumage cylindre 3",
            "تقطيع إشعال في الأسطوانة 3",
            "Cylinder 3 misfire detected"
        ),
        entry(
            "P0304", DtcSeverity.URGENT,
            "Raté d'allumage cylindre 4",
            "تقطيع إشعال في الأسطوانة 4",
            "Cylinder 4 misfire detected"
        ),
        entry(
            "P0305", DtcSeverity.URGENT,
            "Raté d'allumage cylindre 5",
            "تقطيع إشعال في الأسطوانة 5",
            "Cylinder 5 misfire detected"
        ),
        entry(
            "P0306", DtcSeverity.URGENT,
            "Raté d'allumage cylindre 6",
            "تقطيع إشعال في الأسطوانة 6",
            "Cylinder 6 misfire detected"
        ),
        entry(
            "P0325", DtcSeverity.WATCH,
            "Capteur de cliquetis : circuit",
            "حساس الطرق (Knock): عطل في الدائرة",
            "Knock sensor circuit malfunction"
        ),
        entry(
            "P0326", DtcSeverity.WATCH,
            "Capteur de cliquetis : plage ou performance",
            "حساس الطرق (Knock): خارج النطاق أو ضعف الأداء",
            "Knock sensor range or performance"
        ),
        entry(
            "P0335", DtcSeverity.URGENT,
            "Capteur de position vilebrequin : circuit",
            "حساس عمود الكرنك: عطل في الدائرة",
            "Crankshaft position sensor circuit malfunction"
        ),
        entry(
            "P0340", DtcSeverity.WATCH,
            "Capteur de position arbre à cames : circuit",
            "حساس عمود الكامات: عطل في الدائرة",
            "Camshaft position sensor circuit malfunction"
        ),
        entry(
            "P0350", DtcSeverity.WATCH,
            "Circuit primaire/secondaire bobine d'allumage : défaut général",
            "ملف الإشعال: عطل عام في الدائرة الابتدائية/الثانوية",
            "Ignition coil primary/secondary circuit malfunction"
        ),
        entry(
            "P0400", DtcSeverity.WATCH,
            "Débit de recirculation des gaz d'échappement (EGR) : anomalie",
            "تدفق نظام إعادة تدوير العادم (EGR): خلل",
            "Exhaust gas recirculation (EGR) flow malfunction"
        ),
        entry(
            "P0401", DtcSeverity.WATCH,
            "EGR : débit insuffisant",
            "نظام EGR: تدفق غير كافٍ",
            "EGR: insufficient flow detected"
        ),
        entry(
            "P0402", DtcSeverity.WATCH,
            "EGR : débit excessif",
            "نظام EGR: تدفق مفرط",
            "EGR: excessive flow detected"
        ),
        entry(
            "P0420", DtcSeverity.WATCH,
            "Efficacité du catalyseur sous le seuil (ligne 1)",
            "كفاءة المحفز البيئي أقل من الحد (الصف 1)",
            "Catalyst system efficiency below threshold (bank 1)"
        ),
        entry(
            "P0430", DtcSeverity.WATCH,
            "Efficacité du catalyseur sous le seuil (ligne 2)",
            "كفاءة المحفز البيئي أقل من الحد (الصف 2)",
            "Catalyst system efficiency below threshold (bank 2)"
        ),
        entry(
            "P0440", DtcSeverity.WATCH,
            "Circuit de contrôle des vapeurs d'essence (EVAP) : anomalie",
            "نظام التحكم بأبخرة الوقود (EVAP): خلل",
            "Evaporative emission control (EVAP) malfunction"
        ),
        entry(
            "P0441", DtcSeverity.WATCH,
            "EVAP : flux de purge incorrect",
            "نظام EVAP: تدفق تفريغ غير صحيح",
            "EVAP: incorrect purge flow"
        ),
        entry(
            "P0442", DtcSeverity.WATCH,
            "EVAP : fuite détectée (petite)",
            "نظام EVAP: تسريب صغير مكتشف",
            "EVAP: small leak detected"
        ),
        entry(
            "P0446", DtcSeverity.WATCH,
            "EVAP : circuit de mise à l'air libre bloqué",
            "نظام EVAP: دائرة التهوية مسدودة أو عالقة",
            "EVAP: vent control circuit malfunction"
        ),
        entry(
            "P0455", DtcSeverity.WATCH,
            "EVAP : fuite détectée (importante)",
            "نظام EVAP: تسريب كبير مكتشف",
            "EVAP: gross leak detected"
        ),
        entry(
            "P0456", DtcSeverity.WATCH,
            "EVAP : fuite détectée (très petite)",
            "نظام EVAP: تسريب دقيق جداً مكتشف",
            "EVAP: very small leak detected"
        ),
        entry(
            "P0500", DtcSeverity.WATCH,
            "Capteur de vitesse véhicule : signal absent ou incohérent",
            "حساس سرعة المركبة (VSS): إشارة مفقودة أو غير منتظمة",
            "Vehicle speed sensor malfunction"
        ),
        entry(
            "P0505", DtcSeverity.WATCH,
            "Régulation de ralenti : défaut",
            "نظام تنظيم السرعة البطيئة (السلانسيه): عطل",
            "Idle control system malfunction"
        ),
        entry(
            "P0506", DtcSeverity.WATCH,
            "Régime de ralenti trop bas",
            "دوران المحرك عند التوقف منخفض جداً",
            "Idle control system RPM lower than expected"
        ),
        entry(
            "P0507", DtcSeverity.WATCH,
            "Régime de ralenti trop élevé",
            "دوران المحرك عند التوقف مرتفع جداً",
            "Idle control system RPM higher than expected"
        ),
        entry(
            "P0520", DtcSeverity.URGENT,
            "Capteur de pression d'huile moteur : circuit",
            "حساس ضغط زيت المحرك: عطل في الدائرة",
            "Engine oil pressure sensor/switch circuit"
        ),
        entry(
            "P0562", DtcSeverity.WATCH,
            "Tension du système basse",
            "جهد النظام الكهربائي منخفض",
            "System voltage low"
        ),
        entry(
            "P0563", DtcSeverity.WATCH,
            "Tension du système haute",
            "جهد النظام الكهربائي مرتفع",
            "System voltage high"
        ),
        entry(
            "P0600", DtcSeverity.WATCH,
            "Défaut de communication avec le calculateur moteur",
            "عطل في الاتصال مع كمبيوتر المحرك (ECM)",
            "Serial communication link malfunction"
        ),
        entry(
            "P0601", DtcSeverity.WATCH,
            "Calculateur moteur : erreur de mémoire interne",
            "كمبيوتر المحرك: خطأ في الذاكرة الداخلية",
            "Internal control module memory checksum error"
        ),
        entry(
            "P0603", DtcSeverity.WATCH,
            "Calculateur moteur : erreur mémoire à alimentation permanente",
            "كمبيوتر المحرك: خطأ في الذاكرة الدائمة (KAM)",
            "Internal control module keep-alive memory (KAM) error"
        ),
        entry(
            "P0606", DtcSeverity.URGENT,
            "Calculateur moteur : défaut de processeur interne",
            "كمبيوتر المحرك: عطل في المعالج الداخلي",
            "ECM/PCM internal processor fault"
        ),
        entry(
            "P0700", DtcSeverity.WATCH,
            "Boîte de vitesses : défaut signalé au calculateur moteur",
            "ناقل الحركة: عطل مسجل لدى كمبيوتر المحرك",
            "Transmission control system malfunction"
        ),
        entry(
            "P0705", DtcSeverity.WATCH,
            "Capteur de position du sélecteur : signal incohérent",
            "حساس وضع ذراع ناقل الحركة: إشارة غير منتظمة",
            "Transmission range sensor circuit malfunction"
        ),
        entry(
            "P0715", DtcSeverity.WATCH,
            "Capteur de vitesse d'entrée de boîte : circuit",
            "حساس سرعة دخل ناقل الحركة: عطل في الدائرة",
            "Input/turbine speed sensor circuit malfunction"
        ),
        entry(
            "P0720", DtcSeverity.WATCH,
            "Capteur de vitesse de sortie de boîte : circuit",
            "حساس سرعة خرج ناقل الحركة: عطل في الدائرة",
            "Output speed sensor circuit malfunction"
        ),
        entry(
            "P0730", DtcSeverity.WATCH,
            "Rapport de boîte incorrect",
            "نسبة تعشيق ناقل الحركة غير صحيحة",
            "Incorrect gear ratio"
        ),
        entry(
            "P0740", DtcSeverity.WATCH,
            "Embrayage de convertisseur de couple : circuit",
            "قابض محول العزم: عطل في الدائرة",
            "Torque converter clutch circuit malfunction"
        ),

        // --- Groupe B0 : habitacle / confort (générique) ---
        entry(
            "B0001", DtcSeverity.URGENT,
            "Airbag conducteur : circuit",
            "الوسادة الهوائية للسائق: عطل في الدائرة",
            "Driver frontal airbag stage 1 circuit"
        ),
        entry(
            "B0003", DtcSeverity.URGENT,
            "Airbag passager : circuit",
            "الوسادة الهوائية للراكب: عطل في الدائرة",
            "Passenger frontal airbag circuit"
        ),
        entry(
            "B0010", DtcSeverity.URGENT,
            "Prétensionneur ceinture conducteur : circuit",
            "شدّاد حزام أمان السائق: عطل في الدائرة",
            "Driver seatbelt pretensioner circuit"
        ),
        entry(
            "B0012", DtcSeverity.URGENT,
            "Prétensionneur ceinture passager : circuit",
            "شدّاد حزام أمان الراكب: عطل في الدائرة",
            "Passenger seatbelt pretensioner circuit"
        ),
        entry(
            "B0051", DtcSeverity.WATCH,
            "Capteur de choc : circuit",
            "حساس التصادم: عطل في الدائرة",
            "Impact sensor circuit"
        ),
        entry(
            "B0100", DtcSeverity.WATCH,
            "Module de commande de climatisation : défaut général",
            "وحدة التحكم بالتكييف: عطل عام",
            "Climate control module: general malfunction"
        ),

        // --- Groupe C0 : châssis (générique) ---
        entry(
            "C0035", DtcSeverity.WATCH,
            "Capteur de vitesse de roue avant gauche : circuit",
            "حساس سرعة العجلة الأمامية اليسرى: عطل في الدائرة",
            "Left front wheel speed sensor circuit"
        ),
        entry(
            "C0040", DtcSeverity.WATCH,
            "Capteur de vitesse de roue avant droite : circuit",
            "حساس سرعة العجلة الأمامية اليمنى: عطل في الدائرة",
            "Right front wheel speed sensor circuit"
        ),
        entry(
            "C0045", DtcSeverity.WATCH,
            "Capteur de vitesse de roue arrière gauche : circuit",
            "حساس سرعة العجلة الخلفية اليسرى: عطل في الدائرة",
            "Left rear wheel speed sensor circuit"
        ),
        entry(
            "C0050", DtcSeverity.WATCH,
            "Capteur de vitesse de roue arrière droite : circuit",
            "حساس سرعة العجلة الخلفية اليمنى: عطل في الدائرة",
            "Right rear wheel speed sensor circuit"
        ),
        entry(
            "C0110", DtcSeverity.URGENT,
            "Moteur de pompe ABS : circuit",
            "محرك مضخة ABS: عطل في الدائرة",
            "ABS pump motor circuit malfunction"
        ),
        entry(
            "C0121", DtcSeverity.URGENT,
            "Électrovanne ABS : défaut circuit",
            "صمام ملف ABS: عطل في الدائرة",
            "ABS valve relay circuit malfunction"
        ),
        entry(
            "C0161", DtcSeverity.WATCH,
            "Interrupteur de frein de parking : circuit",
            "مفتاح مكبح اليد/الانتظار: عطل في الدائرة",
            "Parking brake switch circuit"
        ),

        // --- Groupe U0 : réseau de bord (générique) ---
        entry(
            "U0001", DtcSeverity.WATCH,
            "Bus de communication véhicule : surcharge ou coupure",
            "ناقل الاتصال بالمركبة (CAN): انقطاع أو حمل زائد",
            "High speed CAN communication bus fault"
        ),
        entry(
            "U0100", DtcSeverity.WATCH,
            "Perte de communication avec le calculateur moteur",
            "فقدان الاتصال مع كمبيوتر المحرك (ECM)",
            "Lost communication with ECM/PCM"
        ),
        entry(
            "U0101", DtcSeverity.WATCH,
            "Perte de communication avec le calculateur de boîte",
            "فقدان الاتصال مع كمبيوتر ناقل الحركة (TCM)",
            "Lost communication with TCM"
        ),
        entry(
            "U0121", DtcSeverity.WATCH,
            "Perte de communication avec le calculateur ABS/ESP",
            "فقدان الاتصال مع وحدة ABS/ESP",
            "Lost communication with ABS/ESP control module"
        ),
        entry(
            "U0140", DtcSeverity.WATCH,
            "Perte de communication avec le calculateur de carrosserie",
            "فقدان الاتصال مع وحدة تحكم الهيكل (BCM)",
            "Lost communication with body control module (BCM)"
        ),
        entry(
            "U0155", DtcSeverity.WATCH,
            "Perte de communication avec le combiné d'instruments",
            "فقدان الاتصال مع لوحة العدادات",
            "Lost communication with instrument panel cluster"
        ),
        entry(
            "U0401", DtcSeverity.WATCH,
            "Données invalides reçues du calculateur moteur",
            "بيانات غير صالحة مستلمة من كمبيوتر المحرك",
            "Invalid data received from ECM/PCM"
        )
    )

    val genericCodes: Map<String, DtcEntry>
        get() = dtcMap

    val size: Int
        get() = dtcMap.size

    fun normalize(code: String): String = code.trim().uppercase(Locale.US)

    fun isGenericFormat(code: String): Boolean = GENERIC_CODE_REGEX.matches(normalize(code))

    fun isManufacturerSpecific(code: String): Boolean =
        MAKER_SPECIFIC_REGEX.matches(normalize(code))

    fun lookup(code: String): DtcEntry? = dtcMap[normalize(code)]

    fun unknownMakerMessage(lang: String = "fr"): String = when (lang.lowercase(Locale.US)) {
        "ar" -> "رمز خاص بالشركة المصنعة: غير مترجم هنا"
        "en" -> "Manufacturer-specific code: not translated here"
        else -> "Code propre au constructeur : non traduit ici"
    }

    fun unknownCodeMessage(lang: String = "fr"): String = when (lang.lowercase(Locale.US)) {
        "ar" -> "رمز غير معروف في هذا القاموس العام"
        "en" -> "Unknown code in this generic dictionary"
        else -> "Code inconnu de ce dictionnaire générique"
    }

    fun severityLabel(severity: DtcSeverity, lang: String = "fr"): String = when (severity) {
        DtcSeverity.URGENT -> when (lang.lowercase(Locale.US)) {
            "ar" -> "عاجل: راجع ورشة صيانة"
            "en" -> "Urgent: visit a workshop"
            else -> "Urgent : consultez un garage"
        }
        DtcSeverity.WATCH -> when (lang.lowercase(Locale.US)) {
            "ar" -> "تحت المراقبة"
            "en" -> "Monitor"
            else -> "À surveiller"
        }
        DtcSeverity.UNKNOWN -> unknownMakerMessage(lang)
    }

    /**
     * Retourne uniquement la traduction vérifiée du code générique.
     * Pour un code constructeur (P1/P2/P3/B1-3/C1-3/U1-3), indique honnêtement
     * qu'il n'est pas traduit ici (n'invente jamais de libellé).
     */
    fun describe(code: String, lang: String = "fr"): String {
        val norm = normalize(code)
        dtcMap[norm]?.let { return it.label(lang) }
        if (isManufacturerSpecific(norm)) return unknownMakerMessage(lang)
        return unknownCodeMessage(lang)
    }

    fun describeWithSeverity(code: String, lang: String = "fr"): String {
        val norm = normalize(code)
        val entry = dtcMap[norm]
        return if (entry != null) {
            "[${severityLabel(entry.severity, lang)}] ${entry.label(lang)}"
        } else if (isManufacturerSpecific(norm)) {
            unknownMakerMessage(lang)
        } else {
            unknownCodeMessage(lang)
        }
    }

    fun decodeVinBrand(vin: String): String {
        val clean = vin.trim().uppercase(Locale.US)
        if (clean.length < 3) return ""
        val wmi2 = clean.substring(0, 2)
        val wmi3 = clean.substring(0, 3)
        return when {
            wmi3 in listOf("VF1", "UU1") -> "Renault / Dacia"
            wmi3 in listOf("VF3", "VR3") -> "Peugeot"
            wmi3 in listOf("VF7", "VR7") -> "Citroën / DS"
            wmi3 in listOf("WVW", "WV1", "WV2", "3VW") -> "Volkswagen"
            wmi3 in listOf("WAU", "WUA") -> "Audi"
            wmi3 == "VSS" -> "SEAT / Cupra"
            wmi3 == "TMB" -> "Škoda"
            wmi3 == "L6T" -> "Geely"
            wmi3 == "LVV" -> "Chery"
            wmi3 == "LGW" -> "Haval / Great Wall"
            wmi3 == "LC0" || wmi3 == "LGX" -> "BYD"
            wmi3 == "LMG" -> "GAC Trumpchi"
            wmi3 == "LSJ" -> "MG Motor"
            wmi3 in listOf("KMH", "TMA", "MAL") -> "Hyundai"
            wmi3 in listOf("KNA", "KND", "U5Y") -> "Kia"
            wmi3 in listOf("WDB", "WDD", "W1K", "W1N") -> "Mercedes-Benz"
            wmi3 in listOf("WBA", "WBS", "WBY") -> "BMW"
            wmi3 in listOf("JTD", "JTK", "SB1", "NMT") -> "Toyota"
            wmi3 in listOf("WF0", "1FA", "1FT") -> "Ford"
            wmi3 in listOf("ZFA", "ZFF") -> "Fiat"
            wmi3 in listOf("W0L", "VXK") -> "Opel / Vauxhall"
            wmi2 == "SJ" || wmi3 in listOf("JN1", "VSK") -> "Nissan"
            wmi2 == "JM" -> "Mazda"
            wmi2 == "JS" -> "Suzuki"
            else -> "VIN $wmi3"
        }
    }
}
