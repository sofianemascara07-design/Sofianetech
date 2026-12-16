package dz.autoprodz.launcher

import java.util.Locale

object DtcDictionary {

    private val dtcMap = mapOf(
        "P0100" to "Circuit débitmètre d'air (MAF) défectueux",
        "P0101" to "Débitmètre d'air (MAF) — plage/rendement",
        "P0102" to "Débitmètre d'air (MAF) — signal faible",
        "P0103" to "Débitmètre d'air (MAF) — signal élevé",
        "P0105" to "Capteur pression collecteur (MAP) — circuit",
        "P0106" to "Capteur pression collecteur (MAP) — plage",
        "P0107" to "Capteur pression collecteur (MAP) — signal faible",
        "P0108" to "Capteur pression collecteur (MAP) — signal élevé",
        "P0110" to "Capteur température air admission (IAT)",
        "P0112" to "Température air admission — signal faible",
        "P0113" to "Température air admission — signal élevé",
        "P0115" to "Sonde température liquide refroidissement (LDR)",
        "P0116" to "Sonde LDR — valeur incohérente",
        "P0117" to "Sonde LDR — court-circuit masse",
        "P0118" to "Sonde LDR — circuit ouvert / +12V",
        "P0120" to "Capteur position papillon (TPS A)",
        "P0121" to "Capteur papillon (TPS) — plage/rendement",
        "P0122" to "Capteur papillon (TPS) — tension basse",
        "P0123" to "Capteur papillon (TPS) — tension haute",
        "P0128" to "Thermostat — température LDR trop basse",
        "P0130" to "Sonde Lambda Amont (B1S1) — circuit",
        "P0131" to "Sonde Lambda Amont (B1S1) — tension basse",
        "P0132" to "Sonde Lambda Amont (B1S1) — tension haute",
        "P0133" to "Sonde Lambda Amont (B1S1) — réponse lente",
        "P0134" to "Sonde Lambda Amont (B1S1) — aucune activité",
        "P0135" to "Chauffage Sonde Lambda (B1S1)",
        "P0136" to "Sonde Lambda Aval (B1S2) — circuit",
        "P0141" to "Chauffage Sonde Lambda Aval (B1S2)",
        "P0170" to "Correction carburant (Banc 1) défectueuse",
        "P0171" to "Mélange trop pauvre (Banc 1) — prise d'air/injecteur",
        "P0172" to "Mélange trop riche (Banc 1)",
        "P0174" to "Mélange trop pauvre (Banc 2)",
        "P0175" to "Mélange trop riche (Banc 2)",
        "P0190" to "Capteur pression rampe carburant (FRP)",
        "P0191" to "Pression rampe carburant — plage/rendement",
        "P0192" to "Capteur pression rampe — tension basse",
        "P0193" to "Capteur pression rampe — tension haute",
        "P0200" to "Circuit injecteur — dysfonctionnement",
        "P0201" to "Injecteur cylindre 1 — circuit",
        "P0202" to "Injecteur cylindre 2 — circuit",
        "P0203" to "Injecteur cylindre 3 — circuit",
        "P0204" to "Injecteur cylindre 4 — circuit",
        "P0234" to "Suralimentation Turbo — pression excessive",
        "P0299" to "Sous-alimentation Turbo — fuite/actuateur",
        "P0300" to "Ratés d'allumage aléatoires / multiples cylindres",
        "P0301" to "Ratés d'allumage cylindre 1",
        "P0302" to "Ratés d'allumage cylindre 2",
        "P0303" to "Ratés d'allumage cylindre 3",
        "P0304" to "Ratés d'allumage cylindre 4",
        "P0325" to "Capteur de cliquetis 1 — circuit",
        "P0335" to "Capteur vilebrequin (PMH) — signal absent",
        "P0336" to "Capteur vilebrequin (PMH) — signal incohérent",
        "P0340" to "Capteur arbre à cames (AAC) — circuit",
        "P0341" to "Capteur arbre à cames (AAC) — calage/plage",
        "P0351" to "Bobine d'allumage A — circuit primaire",
        "P0352" to "Bobine d'allumage B — circuit primaire",
        "P0353" to "Bobine d'allumage C — circuit primaire",
        "P0354" to "Bobine d'allumage D — circuit primaire",
        "P0380" to "Bougies de préchauffage / relais (Diesel)",
        "P0400" to "Vanne EGR — débit recyclage gaz défectueux",
        "P0401" to "Vanne EGR — débit insuffisant (encrassée)",
        "P0402" to "Vanne EGR — débit excessif",
        "P0403" to "Électrovanne EGR — circuit commande",
        "P0420" to "Catalyseur (Banc 1) — efficacité inférieure au seuil",
        "P0441" to "Système EVAP — débit purge incorrect",
        "P0442" to "Système EVAP — petite fuite vapeurs",
        "P0443" to "Électrovanne purge canister (EVAP)",
        "P0455" to "Système EVAP — grande fuite / bouchon réservoir",
        "P0500" to "Capteur vitesse véhicule (VSS)",
        "P0505" to "Régulateur ralenti — anomalie",
        "P0506" to "Ralenti moteur trop bas",
        "P0507" to "Ralenti moteur trop élevé",
        "P0562" to "Tension système / batterie faible",
        "P0563" to "Tension système / alternateur trop élevée",
        "P0600" to "Liaison communication calculateur interne",
        "P0606" to "Processeur calculateur moteur (ECM)",
        "P0685" to "Relais principal calculateur — circuit ouvert",
        "P0700" to "Calculateur boîte automatique (TCU) — défaut mémorisé",
        "P0715" to "Capteur vitesse turbine boîte (BVA)",
        "P0720" to "Capteur vitesse sortie boîte (BVA)",
        "P0730" to "Rapport de démultiplication boîte incorrect",
        "P0741" to "Convertisseur de couple — blocage bloqué OFF",
        "P2002" to "FAP (Filtre à particules) — efficacité insuffisante",
        "P2138" to "Capteur pédale accélérateur — corrélation",
        "P2177" to "Mélange trop pauvre hors ralenti",
        "P2187" to "Mélange trop pauvre au ralenti",
        "P2188" to "Mélange trop riche au ralenti",
        "P2279" to "Fuite d'air admission détectée",
        "U0100" to "Perte communication CAN avec calculateur moteur (ECM)",
        "U0101" to "Perte communication CAN avec boîte (TCU)",
        "U0121" to "Perte communication CAN avec bloc ABS/ESP",
        "U0140" to "Perte communication CAN avec calculateur habitacle (BCM)",
        "U0155" to "Perte communication CAN avec combiné instruments",
        "C0035" to "Capteur vitesse roue avant gauche (ABS)"
    )

    fun describe(code: String): String {
        val norm = code.trim().uppercase(Locale.US)
        return dtcMap[norm] ?: when (norm.firstOrNull()) {
            'P' -> "Défaut Groupe Motopropulseur (Moteur / Boîte)"
            'C' -> "Défaut Châssis (ABS / ESP / Direction)"
            'B' -> "Défaut Carrosserie (Airbag / Habitacle / Clim)"
            'U' -> "Défaut Réseau Bus CAN / Communication"
            else -> "Code défaut calculateur"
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
