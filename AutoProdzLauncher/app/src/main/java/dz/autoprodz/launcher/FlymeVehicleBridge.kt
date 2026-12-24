package dz.autoprodz.launcher

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import java.io.Closeable
import java.lang.reflect.Method

/**
 * Plateforme embarquée détectée automatiquement selon la version Android du poste.
 */
enum class VehiclePlatform {
    /** Geely Coolray 2025-2027, Binyue L, Belgee X50+ (Android 12+, API >= 31). */
    FLYME_AUTO,

    /** Geely Coolray Super Max / anciens postes GKUI (Android 9-, API <= 28). */
    GKUI_LEGACY,

    /** Variantes Android 10/11 (API 29-30) : mode compatible générique. */
    GENERIC_ANDROID
}

enum class LinkType {
    CARPLAY,
    ANDROID_AUTO,
    CARLINK,
    HICAR,
    FLYMELINK
}

enum class SceneMode {
    CAMPING,
    NAP
}

/**
 * Pont unifié Flyme Auto / GKUI / Android Automotive VHAL pour AutoProdz Launcher Pro.
 *
 * - Détecte automatiquement `FLYME_AUTO` (SDK >= 31) vs `GKUI_LEGACY` (SDK <= 28).
 * - Lance les activités natives véhicule (Clim, Sièges, Caméra 360°, CarPlay/HiCar, Scènes, Énergie, Réglages)
 *   avec chaîne de fallbacks anti-crash.
 * - Gère le multitâche / écran scindé (inspiré de `com.coolray.split` et `com.coolray.tasks`).
 * - Pilote et lit les propriétés HVAC via `CarPropertyManager` en réflexion sécurisée
 *   (aucune dépendance compile-time requise sur `android.car`).
 */
class FlymeVehicleBridge(
    context: Context,
    private val accessibilityServiceProvider: (() -> AccessibilityService?)? = null
) : Closeable {

    private val appContext = context.applicationContext

    val platform: VehiclePlatform = when {
        Build.VERSION.SDK_INT >= 31 -> VehiclePlatform.FLYME_AUTO
        Build.VERSION.SDK_INT <= 28 -> VehiclePlatform.GKUI_LEGACY
        else -> VehiclePlatform.GENERIC_ANDROID
    }

    private var carInstance: Any? = null
    private var carPropertyManager: Any? = null
    private var getPropertyMethod: Method? = null
    private var setFloatMethod: Method? = null
    private var setIntMethod: Method? = null
    private var setBooleanMethod: Method? = null
    private var isVhalReady: Boolean = false

    val hasVhalAccess: Boolean
        get() = isVhalReady && carPropertyManager != null

    init {
        initCarPropertyManagerSafely()
    }

    // -----------------------------------------------------------------------------------------
    // 1. Lanceurs d'activités natives du véhicule (avec fallback automatique)
    // -----------------------------------------------------------------------------------------

    /** Ouvre la climatisation native Flyme Auto ou le fallback ECARX sur Android 9. */
    fun openHvacClimate(): Boolean {
        val attempts = if (platform == VehiclePlatform.GKUI_LEGACY) {
            listOf(
                { startAction("com.ecarx.action.CLIMATE") },
                { startComponent("com.ecarx.hvac", "com.ecarx.hvac.MainActivity") },
                { startAction("com.flyme.auto.hvac.action.ACTION_CLIMATE_HOME") },
                { startComponent("com.flyme.auto.hvac", "com.flyme.auto.hvac.home.HvacHomeActivity") }
            )
        } else {
            listOf(
                { startComponent("com.flyme.auto.hvac", "com.flyme.auto.hvac.home.HvacHomeActivity") },
                { startAction("com.flyme.auto.hvac.action.ACTION_CLIMATE_HOME") },
                { startAction("com.ecarx.action.CLIMATE") },
                { launchPackage("com.flyme.auto.hvac") }
            )
        }
        return runFirstSuccess(attempts)
    }

    /** Ouvre les réglages des sièges chauffants / ventilés. */
    fun openSeatSettings(): Boolean {
        return runFirstSuccess(
            listOf(
                { startAction("com.flyme.auto.hvac.action.ACTION_SEAT_SET") },
                { openHvacClimate() }
            )
        )
    }

    /** Ouvre la caméra 360° (AVM) avec fallback service TS AVM et broadcast caméra. */
    fun openCamera360(): Boolean {
        return runFirstSuccess(
            listOf(
                { startComponent("com.ecarx.parking", "com.ecarx.parking.MainAvmActivity") },
                { startServiceComponent("com.ecarx.parking", "com.ecarx.parking.AvmEnterService") },
                { launchPackage("com.ts.avm.avmservice") },
                { startServiceComponent("com.ts.avm.avmservice", "com.ts.avm.avmservice.AvmService") },
                { sendBroadcastAction("com.jsbd.avm.OPEN") },
                { sendBroadcastAction("com.ecarx.parking.action.OPEN_AVM") }
            )
        )
    }

    /** Ouvre la passerelle smartphone selon le protocole demandé. */
    fun openSmartphoneLink(type: LinkType): Boolean {
        val targetPkg = when (type) {
            LinkType.CARPLAY, LinkType.ANDROID_AUTO -> "com.njda.adapter"
            LinkType.CARLINK, LinkType.HICAR -> "com.geely.linkhmi"
            LinkType.FLYMELINK -> "com.flyme.linkUnion"
        }
        return runFirstSuccess(
            listOf(
                { launchPackage(targetPkg) },
                {
                    // Fallback ZLink si présent sur des variantes export / aftermarket
                    if (type == LinkType.CARPLAY || type == LinkType.ANDROID_AUTO) {
                        launchPackage("com.zjinnova.zlink")
                    } else {
                        false
                    }
                }
            )
        )
    }

    /** Lance un mode scène Flyme Auto (Camping ou Repos / Sieste). */
    fun openSceneMode(mode: SceneMode): Boolean {
        val (pkg, activity) = when (mode) {
            SceneMode.CAMPING ->
                "com.flyme.auto.scenedirector" to "com.flyme.auto.scenedirector.activities.camping.CampingActivity"
            SceneMode.NAP ->
                "com.flyme.auto.scenedirector" to "com.flyme.auto.scenedirector.activities.nap.RestActivity"
        }
        return runFirstSuccess(
            listOf(
                { startComponent(pkg, activity) },
                { launchPackage(pkg) }
            )
        )
    }

    /** Ouvre les paramètres véhicule Flyme Auto (repli vers les paramètres Android). */
    fun openVehicleSettings(): Boolean {
        return runFirstSuccess(
            listOf(
                { startComponent("com.flyme.auto.settings", "com.flyme.auto.settings.SettingsActivity") },
                { launchPackage("com.flyme.auto.settings") },
                { startAction(Settings.ACTION_SETTINGS) }
            )
        )
    }

    /** Ouvre le moniteur d'énergie / consommation Flyme Auto. */
    fun openEnergyMonitor(): Boolean {
        return runFirstSuccess(
            listOf(
                { startComponent("com.flyme.auto.energy", "com.flyme.auto.energy.EnergyActivity") },
                { launchPackage("com.flyme.auto.energy") }
            )
        )
    }

    // -----------------------------------------------------------------------------------------
    // 2. Multitâche et écran scindé (inspiré de com.coolray.*)
    // -----------------------------------------------------------------------------------------

    /**
     * Tente d'ouvrir `com.coolray.split/.SplitPickerActivity` si installé,
     * sinon lance l'application cible en écran adjacent (`FLAG_ACTIVITY_LAUNCH_ADJACENT`).
     */
    fun launchSplitScreen(targetPackage: String): Boolean {
        if (isPackageInstalled("com.coolray.split")) {
            val splitOpened = startComponent(
                "com.coolray.split",
                "com.coolray.split.SplitPickerActivity"
            ) {
                putExtra("target_package", targetPackage)
            }
            if (splitOpened) return true
        }

        return try {
            val intent = appContext.packageManager.getLaunchIntentForPackage(targetPackage)
                ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                intent.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or Intent.FLAG_ACTIVITY_NEW_TASK)
            } else {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Ouvre le gestionnaire de tâches `com.coolray.tasks/.TaskActivity` avec repli sur
     * `GLOBAL_ACTION_RECENTS` via le service d'accessibilité s'il est actif.
     */
    fun openTaskManager(): Boolean {
        if (startComponent("com.coolray.tasks", "com.coolray.tasks.TaskActivity")) {
            return true
        }
        return try {
            val service = accessibilityServiceProvider?.invoke()
            service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS) ?: false
        } catch (_: Throwable) {
            false
        }
    }

    // -----------------------------------------------------------------------------------------
    // 3. Contrôle VHAL / Climatisation via CarPropertyManager (réflexion sécurisée)
    // -----------------------------------------------------------------------------------------

    private fun initCarPropertyManagerSafely() {
        try {
            val carClass = Class.forName("android.car.Car")
            val createCar = carClass.getMethod("createCar", Context::class.java)
            val car = createCar.invoke(null, appContext) ?: return
            carInstance = car

            val getCarManager = carClass.getMethod("getCarManager", String::class.java)
            val mgr = getCarManager.invoke(car, "property") ?: return
            carPropertyManager = mgr

            val mgrClass = mgr.javaClass
            getPropertyMethod = mgrClass.getMethod(
                "getProperty",
                Class::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
            setFloatMethod = mgrClass.getMethod(
                "setFloatProperty",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Float::class.javaPrimitiveType
            )
            setIntMethod = mgrClass.getMethod(
                "setIntProperty",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
            setBooleanMethod = mgrClass.getMethod(
                "setBooleanProperty",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType
            )
            isVhalReady = true
        } catch (_: Throwable) {
            // `android.car` absent ou permission privilégiée non accordée : échec silencieux garanti.
            isVhalReady = false
        }
    }

    // Lecture et réglage de la température climatisation (°C) — ID 291504903
    fun getHvacTemperature(areaId: Int = DEFAULT_SEAT_AREA_ID): Float? =
        readCarProperty(PROP_HVAC_TEMPERATURE_SET, areaId, Float::class.javaObjectType)

    fun setHvacTemperature(celsius: Float, areaId: Int = DEFAULT_SEAT_AREA_ID): Boolean =
        writeFloatProperty(PROP_HVAC_TEMPERATURE_SET, areaId, celsius.coerceIn(16f, 32f))

    // Vitesse de ventilation — ID 356517120
    fun getHvacFanSpeed(areaId: Int = DEFAULT_SEAT_AREA_ID): Int? =
        readCarProperty(PROP_HVAC_FAN_SPEED, areaId, Int::class.javaObjectType)

    fun setHvacFanSpeed(level: Int, areaId: Int = DEFAULT_SEAT_AREA_ID): Boolean =
        writeIntProperty(PROP_HVAC_FAN_SPEED, areaId, level.coerceIn(0, 8))

    // Compresseur A/C — ID 354419973
    fun getHvacAcOn(areaId: Int = DEFAULT_SEAT_AREA_ID): Boolean? =
        readCarProperty(PROP_HVAC_AC_ON, areaId, Boolean::class.javaObjectType)

    fun setHvacAcOn(enabled: Boolean, areaId: Int = DEFAULT_SEAT_AREA_ID): Boolean =
        writeBooleanProperty(PROP_HVAC_AC_ON, areaId, enabled)

    // Mode AUTO climatisation — ID 354419978
    fun getHvacAutoOn(areaId: Int = DEFAULT_SEAT_AREA_ID): Boolean? =
        readCarProperty(PROP_HVAC_AUTO_ON, areaId, Boolean::class.javaObjectType)

    fun setHvacAutoOn(enabled: Boolean, areaId: Int = DEFAULT_SEAT_AREA_ID): Boolean =
        writeBooleanProperty(PROP_HVAC_AUTO_ON, areaId, enabled)

    // Recirculation d'air — ID 354419976
    fun getHvacRecircOn(areaId: Int = DEFAULT_SEAT_AREA_ID): Boolean? =
        readCarProperty(PROP_HVAC_RECIRC_ON, areaId, Boolean::class.javaObjectType)

    fun setHvacRecircOn(enabled: Boolean, areaId: Int = DEFAULT_SEAT_AREA_ID): Boolean =
        writeBooleanProperty(PROP_HVAC_RECIRC_ON, areaId, enabled)

    // Direction du flux d'air (visage / pieds / pare-brise) — ID 356517121
    fun getHvacFanDirection(areaId: Int = DEFAULT_SEAT_AREA_ID): Int? =
        readCarProperty(PROP_HVAC_FAN_DIRECTION, areaId, Int::class.javaObjectType)

    fun setHvacFanDirection(direction: Int, areaId: Int = DEFAULT_SEAT_AREA_ID): Boolean =
        writeIntProperty(PROP_HVAC_FAN_DIRECTION, areaId, direction)

    // Dégivrage / désembuage pare-brise — ID 320865540
    fun setHvacDefroster(enabled: Boolean, areaId: Int = FRONT_WINDSHIELD_AREA_ID): Boolean =
        writeBooleanProperty(PROP_HVAC_DEFROSTER, areaId, enabled)

    // Alimentation générale climatisation — ID 354419984
    fun setHvacPowerOn(enabled: Boolean, areaId: Int = DEFAULT_SEAT_AREA_ID): Boolean =
        writeBooleanProperty(PROP_HVAC_POWER_ON, areaId, enabled)

    // Chauffage / ventilation siège — ID 356517131 (négatif = froid, positif = chaud selon OEM)
    fun getSeatTemperature(areaId: Int = DEFAULT_SEAT_AREA_ID): Int? =
        readCarProperty(PROP_HVAC_SEAT_TEMPERATURE, areaId, Int::class.javaObjectType)

    fun setSeatTemperature(level: Int, areaId: Int = DEFAULT_SEAT_AREA_ID): Boolean =
        writeIntProperty(PROP_HVAC_SEAT_TEMPERATURE, areaId, level.coerceIn(-3, 3))

    // Chauffage volant — ID 356517133
    fun getSteeringWheelHeat(areaId: Int = GLOBAL_AREA_ID): Int? =
        readCarProperty(PROP_HVAC_STEERING_WHEEL_HEAT, areaId, Int::class.javaObjectType)

    fun setSteeringWheelHeat(level: Int, areaId: Int = GLOBAL_AREA_ID): Boolean =
        writeIntProperty(PROP_HVAC_STEERING_WHEEL_HEAT, areaId, level.coerceIn(0, 3))

    @Suppress("UNCHECKED_CAST")
    private fun <T> readCarProperty(propId: Int, areaId: Int, valueClass: Class<T>): T? {
        val mgr = carPropertyManager ?: return null
        val getter = getPropertyMethod ?: return null
        return try {
            val carPropValue = getter.invoke(mgr, valueClass, propId, areaId) ?: return null
            val getValue = carPropValue.javaClass.getMethod("getValue")
            getValue.invoke(carPropValue) as? T
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeFloatProperty(propId: Int, areaId: Int, value: Float): Boolean {
        val mgr = carPropertyManager ?: return false
        val setter = setFloatMethod ?: return false
        return try {
            setter.invoke(mgr, propId, areaId, value)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun writeIntProperty(propId: Int, areaId: Int, value: Int): Boolean {
        val mgr = carPropertyManager ?: return false
        val setter = setIntMethod ?: return false
        return try {
            setter.invoke(mgr, propId, areaId, value)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun writeBooleanProperty(propId: Int, areaId: Int, value: Boolean): Boolean {
        val mgr = carPropertyManager ?: return false
        val setter = setBooleanMethod ?: return false
        return try {
            setter.invoke(mgr, propId, areaId, value)
            true
        } catch (_: Throwable) {
            false
        }
    }

    override fun close() {
        val car = carInstance ?: return
        try {
            car.javaClass.getMethod("disconnect").invoke(car)
        } catch (_: Throwable) {
            // Ignoré
        } finally {
            carInstance = null
            carPropertyManager = null
            isVhalReady = false
        }
    }

    // -----------------------------------------------------------------------------------------
    // Helpers Intent sécurisés
    // -----------------------------------------------------------------------------------------

    private fun runFirstSuccess(attempts: List<() -> Boolean>): Boolean {
        for (attempt in attempts) {
            if (attempt()) return true
        }
        return false
    }

    private fun isPackageInstalled(packageName: String): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageInfo(packageName, 0)
        }
        true
    } catch (_: Throwable) {
        false
    }

    private fun startComponent(
        pkg: String,
        cls: String,
        configure: (Intent.() -> Unit)? = null
    ): Boolean = try {
        val intent = Intent().apply {
            component = ComponentName(pkg, cls)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            configure?.invoke(this)
        }
        appContext.startActivity(intent)
        true
    } catch (_: Throwable) {
        false
    }

    private fun startServiceComponent(pkg: String, cls: String): Boolean = try {
        val intent = Intent().apply {
            component = ComponentName(pkg, cls)
        }
        appContext.startService(intent) != null
    } catch (_: Throwable) {
        false
    }

    private fun startAction(action: String): Boolean = try {
        val intent = Intent(action).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        appContext.startActivity(intent)
        true
    } catch (_: Throwable) {
        false
    }

    private fun sendBroadcastAction(action: String): Boolean = try {
        appContext.sendBroadcast(Intent(action))
        true
    } catch (_: Throwable) {
        false
    }

    private fun launchPackage(packageName: String): Boolean {
        return try {
            val intent = appContext.packageManager.getLaunchIntentForPackage(packageName)
                ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    companion object {
        // IDs VHAL standard Android Automotive HVAC
        const val PROP_HVAC_TEMPERATURE_SET = 291504903
        const val PROP_HVAC_FAN_SPEED = 356517120
        const val PROP_HVAC_FAN_DIRECTION = 356517121
        const val PROP_HVAC_AC_ON = 354419973
        const val PROP_HVAC_AUTO_ON = 354419978
        const val PROP_HVAC_RECIRC_ON = 354419976
        const val PROP_HVAC_POWER_ON = 354419984
        const val PROP_HVAC_DEFROSTER = 320865540
        const val PROP_HVAC_SEAT_TEMPERATURE = 356517131
        const val PROP_HVAC_STEERING_WHEEL_HEAT = 356517133

        // Directions standard de flux d'air (bitmask AAOS CarHvacManager)
        const val FAN_DIR_FACE = 0x1
        const val FAN_DIR_FLOOR = 0x2
        const val FAN_DIR_FACE_FLOOR = 0x3
        const val FAN_DIR_DEFROST = 0x4
        const val FAN_DIR_DEFROST_FLOOR = 0x6

        // Zones standard VehicleAreaSeat (conducteur avant gauche), pare-brise et globale
        const val DEFAULT_SEAT_AREA_ID = 0x1
        const val FRONT_WINDSHIELD_AREA_ID = 0x1
        const val GLOBAL_AREA_ID = 0x0
    }
}

// ============================================================================================
// EXEMPLE D'APPEL DANS `MainActivity.kt` (AutoProdz Launcher Pro)
// ============================================================================================
// private lateinit var flymeBridge: FlymeVehicleBridge
//
// // Dans onCreate() :
// flymeBridge = FlymeVehicleBridge(this)
// btnClimate.setOnClickListener { flymeBridge.openHvacClimate() }
// btnAvm.setOnClickListener { flymeBridge.openCamera360() }
// btnCarPlay.setOnClickListener { flymeBridge.openSmartphoneLink(LinkType.CARPLAY) }
// btnCamping.setOnClickListener { flymeBridge.openSceneMode(SceneMode.CAMPING) }
// btnSplitMaps.setOnClickListener { flymeBridge.launchSplitScreen("com.google.android.apps.maps") }
// if (flymeBridge.hasVhalAccess) {
//     flymeBridge.setHvacTemperature(22.0f)
//     flymeBridge.setHvacAutoOn(true)
// }
//
// // Dans onDestroy() :
// flymeBridge.close()
