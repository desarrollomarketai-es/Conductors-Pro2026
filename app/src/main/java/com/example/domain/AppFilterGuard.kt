package com.example.domain

import java.util.Locale

/**
 * High-reliability security and privacy guard for the Ride Offer Assistant.
 * Exclusively permits verified rideshare driver applications (Uber, DiDi, Cabify, aRemo, 99, Bolt).
 * Strictly filters and blocks all messaging apps (WhatsApp, Telegram), media galleries, photos,
 * cameras, social feeds, browsers, banks, and system launchers to prevent fake trip popups.
 */
object AppFilterGuard {

    /**
     * Exact package names and package substrings that MUST BE BLOCKED unconditionally.
     */
    private val BLOCKED_PACKAGE_SUBSTRINGS = listOf(
        // WhatsApp
        "com.whatsapp",
        "com.whatsapp.w4b",
        "whatsapp",

        // Telegram
        "org.telegram.messenger",
        "org.thunderdog.chopin",
        "org.telegram.plus",
        "org.telegram.messenger.web",
        "telegram",

        // Photos, Gallery, Media viewers
        "com.google.android.apps.photos",
        "com.google.android.apps.photosgo",

        "com.sec.android.gallery3d",
        "com.android.gallery3d",
        "com.miui.gallery",
        "com.huawei.photos",
        "com.coloros.gallery3d",
        "com.oppo.gallery3d",
        "com.vivo.gallery",
        "com.oneplus.gallery",
        "gallery",
        "photos",
        "photoviewer",
        "imageviewer",

        // Cameras
        "com.sec.android.app.camera",
        "com.android.camera",
        "com.google.android.googlecamera",
        "camera",

        // Social Networks & Messengers
        "com.facebook.katana",
        "com.facebook.orca",
        "com.facebook.lite",
        "com.instagram.android",
        "com.zhiliaoapp.musically", // TikTok
        "com.twitter.android",
        "org.thoughtcrime.securesms", // Signal
        "com.discord",
        "com.reddit.frontpage",
        "com.snapchat.android",
        "com.viber.voip",
        "com.skype.raider",
        "com.microsoft.teams",
        "messenger",

        // Web Browsers
        "com.android.chrome",
        "org.mozilla.firefox",
        "com.sec.android.app.sbrowser",
        "com.opera.browser",
        "com.brave.browser",
        "com.microsoft.emmx",
        "browser",

        // Files & Documents
        "com.google.android.apps.nbu.files",
        "com.android.documentsui",
        "com.adobe.reader",
        "filemanager",

        // Financial, Banking & Wallets
        "com.mercadopago.wallet",
        "com.mercadolibre",
        "ar.com.santander.rio.mbanking",
        "com.bbva.net_argentina",
        "ar.com.galicia.mobile",
        "com.bancogalicia.galicia",
        "com.itau",
        "com.bradesco",
        "com.nubank",
        "com.uala",

        // System UI & Launchers
        "com.android.systemui",
        "com.google.android.apps.nexuslauncher",
        "com.sec.android.app.launcher",
        "com.miui.home",
        "com.huawei.android.launcher",
        "launcher",
        "systemui",

        // Our own app
        "com.example",
        "com.aistudio.calculadoraconductor",
        "com.marketai.conductorespro"
    )

    /**
     * Allowed driver packages (Strict driver editions only; passenger and food delivery apps are excluded)
     */
    private val ALLOWED_DRIVER_PACKAGES = listOf(
        "com.ubercab.driver",
        "com.didiglobal.driver",
        "com.sdu.didi.gui",
        "com.didichuxing.driver",
        "com.taxis99.driver",
        "com.cabify.driver",
        "com.aremo.driver",
        "com.aremo.conductor",
        "ar.com.aremo.driver",
        "sinet.startup.indriver",
        "com.indriver.driver",
        "ee.mtakso.driver"
    )

    /**
     * Checks if a package name belongs to a forbidden app (messaging, gallery, photos, etc.)
     */
    fun isBlockedPackage(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val lower = packageName.lowercase(Locale.ROOT)
        return BLOCKED_PACKAGE_SUBSTRINGS.any { lower.contains(it) }
    }

    /**
     * Checks if a package name belongs to an authorized rideshare platform.
     * Rejects passenger and delivery apps.
     */
    fun isAllowedDriverPackage(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val lower = packageName.lowercase(Locale.ROOT)
        // If it's explicitly blocked, never allow it
        if (isBlockedPackage(lower)) return false
        // Exclude passenger and food delivery apps explicitly
        if (lower.contains("passenger") || lower.contains("eats") || lower.contains("rider") || lower.contains("cliente")) {
            return false
        }
        return ALLOWED_DRIVER_PACKAGES.any { lower.contains(it) } ||
                ((lower.contains("uber") || lower.contains("didi") || lower.contains("cabify") || lower.contains("aremo") || lower.contains("indriver") || lower.contains("indrive")) &&
                        (lower.contains("driver") || lower.contains("conductor") || lower.contains("motorista")))
    }

    /**
     * Detects unmistakable WhatsApp, Telegram, social chat, or photo viewer signals in raw extracted text.
     */
    fun containsBlockedChatOrMediaSignals(text: String): Boolean {
        if (text.isBlank()) return false
        val lower = text.lowercase(Locale.ROOT)

        // 1. WhatsApp contact alias prefix e.g. "~ Carlos"
        if (text.contains("~ ") || text.contains("~\t") || Regex("""~\s*[A-Za-zÁÉÍÓÚáéíóúñÑ]""").containsMatchIn(text)) {
            return true
        }

        // 2. Phone numbers in headers or chat messages e.g. "+54 9 11 3469-0237", "+1 234 567 8900"
        if (Regex("""\+\d{1,3}[\s-]?\d{1,4}[\s-]?\d{3,4}[\s-]?\d{3,5}""").containsMatchIn(text)) {
            return true
        }

        // 3. WhatsApp / Telegram message input box hints (including standalone "Mensaje")
        if (Regex("""\b(mensaje|escribe un mensaje|escribir mensaje|escreva uma mensagem|type a message|mensagem|message)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) &&
            (lower.contains("mensaje") || lower.contains("mensagem") || lower.contains("message"))
        ) {
            // If the text contains the standalone chat input placeholder "Mensaje"
            val lines = text.split("\n", "\r").map { it.trim().lowercase(Locale.ROOT) }
            if (lines.any { it == "mensaje" || it == "mensagem" || it == "message" || it.startsWith("escribe un mensaje") || it.startsWith("type a message") }) {
                return true
            }
        }

        // 4. Chat conversation laughters, questions and typical social chatter
        if (Regex("""\b(jaja|jajaj|jajaja|jajajaj|jeje|jejeje|jojo|kkkk|hahaha|haha)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) ||
            lower.contains("jajaj") ||
            lower.contains("hace tanto de eso") ||
            lower.contains("???")
        ) {
            return true
        }

        // 5. Chat reactions & casual emojis
        if (text.contains("🥺") || text.contains("😂") || text.contains("🤣") ||
            text.contains("😅") || text.contains("😍") || text.contains("🙏") ||
            text.contains("👍") || text.contains("❤️") || text.contains("❤")
        ) {
            return true
        }

        // 6. WhatsApp delivery status checks and chat signatures
        if (Regex("""\b\d{1,2}:\d{2}\s*(?:✓|✔|\u2713|\u2714)""").containsMatchIn(text) ||
            text.contains("✓✓") ||
            lower.contains("whatsapp") ||
            lower.contains("telegram") ||
            lower.contains("últ. vez") ||
            lower.contains("ult. vez") ||
            lower.contains("visto por última vez") ||
            lower.contains("cifrado de extremo a extremo") ||
            lower.contains("mensajes y llamadas están cifrados") ||
            lower.contains("mensajes destacados") ||
            lower.contains("reenviado") ||
            lower.contains("reenviada") ||
            lower.contains("audio de ") ||
            lower.contains("mensaje de voz") ||
            lower.contains("grabando audio") ||
            lower.contains("videollamada") ||
            lower.contains("llamada perdida") ||
            lower.contains("adjuntar archivo") ||
            lower.contains("compartir contacto") ||
            lower.contains("whatsapp web") ||
            lower.contains("telegram web")
        ) {
            return true
        }

        // 7. Quest / Challenges / Promo bonuses (only reject if no active ride offer action is present)
        val hasOfferActionInText = lower.contains("toca para aceptar") ||
                lower.contains("toque para aceitar") ||
                lower.contains("desliza para aceptar") ||
                lower.contains("deslize para aceitar") ||
                lower.contains("radar de viajes") ||
                lower.contains("oferta del pasajero") ||
                (lower.contains("aceptar") && (lower.contains("km") || lower.contains("min")))

        if (!hasOfferActionInText && (
                lower.contains("en premios") ||
                lower.contains("en premio") ||
                lower.contains("te esperan hasta") ||
                lower.contains("te espera hasta") ||
                lower.contains("premios!") ||
                lower.contains("premios !") ||
                Regex("""\b(completa|completá|complete)\s+\d+\s*(?:viaje|viajes|corrida|corridas)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
            )
        ) {
            return true
        }

        // 8. Photo gallery, image viewer & camera UI text signatures
        if (lower.contains("detalles de la imagen") ||
            lower.contains("detalles de la foto") ||
            lower.contains("guardar en el dispositivo") ||
            lower.contains("guardar en galería") ||
            lower.contains("guardar en la galería") ||
            lower.contains("mover a papelera") ||
            lower.contains("editar foto") ||
            lower.contains("recortar imagen") ||
            lower.contains("establecer como fondo") ||
            lower.contains("captura de pantalla") ||
            lower.contains("screenshot") ||
            lower.contains("álbum") ||
            lower.contains("album") ||
            lower.contains("almacenamiento interno") ||
            lower.contains("resolución:") ||
            lower.contains("dcim/") ||
            lower.contains("img_20") ||
            lower.contains("1080 x 1920") ||
            lower.contains("1920 x 1080")
        ) {
            return true
        }

        // 9. Social media feed signatures
        if (lower.contains("me gusta") ||
            lower.contains("comentar") ||
            lower.contains("compartir publicación") ||
            lower.contains("guardar en colección") ||
            lower.contains("seguir a ") ||
            lower.contains("siguiendo") ||
            lower.contains("historias de ") ||
            lower.contains("reels") ||
            lower.contains("publicaciones")
        ) {
            return true
        }

        return false
    }

    /**
     * Detecta pantallas de ganancias/billetera del conductor aunque el mapa de fondo
     * también exponga distancias o tiempos. Las métricas km/min por sí solas NO son
     * prueba de una oferta. Solo una acción/marcador inequívoco de oferta permite
     * que una tarjeta real conviva con textos de resumen del fondo.
     */
    fun isEarningsOrWalletScreen(text: String): Boolean {
        if (text.isBlank()) return false
        val lower = text.lowercase(Locale.ROOT)
        val hasExplicitOfferCard = listOf(
            "toca para aceptar", "toque para aceitar", "desliza para aceptar",
            "deslize para aceitar", "aceptar por", "oferta del pasajero",
            "oferta de viaje", "solicitud de viaje", "nueva solicitud",
            "viaje disponible", "radar de viajes", "poné tu precio", "pone tu precio"
        ).any { lower.contains(it) }

        val strongEarningsMarkers = listOf(
            "ganancias de hoy", "ganancias del día", "ganancias del dia",
            "ganancias de la semana", "ganancias de esta semana", "resumen de ganancias",
            "mis ganancias", "ingresos de hoy", "ganhos de hoje", "ganhos da semana",
            "total de hoy", "total del día", "total del dia", "ganado hoy",
            "saldo actual", "saldo disponible", "tu saldo", "billetera", "carteira",
            "wallet", "earnings summary", "today's earnings", "weekly earnings",
            "payout", "transferir", "retirar dinero", "retirar fondos"
        )
        val hasStrongEarningsMarker = strongEarningsMarkers.any { lower.contains(it) }
        val hasMoneyValue = Regex(
            """(?i)(?:ARS|USD|BRL|R\$|\$)\s*[0-9][0-9.,]*|[0-9][0-9.,]*\s*(?:ARS|USD|BRL)"""
        ).containsMatchIn(text)

        // Los indicadores fuertes de resumen prevalecen sobre km/min del mapa.
        // Una oferta explícita puede coexistir con un resumen del fondo.
        if (hasStrongEarningsMarker && hasMoneyValue && !hasExplicitOfferCard) return true

        // Fallback para paneles menos explícitos: al menos dos señales de resumen,
        // y nunca bloquear una tarjeta que sí tiene una acción inequívoca de oferta.
        val secondarySignals = listOf(
            "ganancias", "ingresos", "saldo", "resumen", "hoy", "semana",
            "tiempo conectado", "tiempo en línea", "tiempo en linea", "viajes completados"
        ).count { lower.contains(it) }
        return secondarySignals >= 2 && hasMoneyValue && !hasExplicitOfferCard
    }

    /**
     * Strict requirement: A valid incoming offer MUST contain explicit, authentic incoming ride offer markers.
     * Being inside a driver app is NOT sufficient (user could be viewing earnings, profile, wallet, map, or history).
     * This prevents non-alert screens, messages, summaries, and arbitrary numbers from opening overlay windows.
     */
    fun hasAuthenticDriverOfferBrand(text: String, sourcePackage: String): Boolean {
        if (text.isBlank() || text.length < 6) return false

        // Rejection check: If raw text has chat, phone number or promo quest markers, reject immediately
        if (containsBlockedChatOrMediaSignals(text)) {
            return false
        }

        val lower = text.lowercase(Locale.ROOT)
        if (isEarningsOrWalletScreen(text)) return false

        val hasExplicitTripMetrics = Regex("""(?i)\b\d+(?:[.,]\d+)?\s*(?:km|m)\b""").containsMatchIn(lower) &&
                Regex("""(?i)\b\d+\s*min(?:uto|utos|s)?\b""").containsMatchIn(lower)

        val hasActiveIncomingOfferAction = hasExplicitTripMetrics ||
                lower.contains("me interesa") ||
                lower.contains("toca para aceptar") ||
                lower.contains("toque para aceitar") ||
                lower.contains("desliza para aceptar") ||
                lower.contains("deslize para aceitar") ||
                lower.contains("me interesa") ||
                lower.contains("accept") ||
                lower.contains("aceptar por") ||
                lower.contains("aceptar viaje") ||
                lower.contains("aceptar reserva") ||
                lower.contains("confirmar") ||
                lower.contains("tomar viaje") ||
                lower.contains("igualar") ||
                lower.contains("coincidir") ||
                lower.contains("poné tu precio") ||
                lower.contains("pone tu precio") ||
                lower.contains("radar de viajes") ||
                lower.contains("radar de viagens") ||
                lower.contains("radar de solicitud de viaje") ||
                lower.contains("oferta del pasajero") ||
                lower.contains("solicitud de viaje") ||
                lower.contains("viaje disponible") ||
                lower.contains("nueva solicitud") ||
                lower.contains("viaje exclusivo") ||
                (lower.contains("exclusivo") && (lower.contains("km") || lower.contains("min") || lower.contains("aceptar"))) ||
                (lower.contains("aceptar") && (lower.contains("km") || lower.contains("min")))

        // Strict rejection: Screens showing balance, wallet, earnings summary or payout are NEVER incoming offers!
        if (lower.contains("saldo") ||
            lower.contains("tu saldo") ||
            lower.contains("saldo actual") ||
            lower.contains("saldo disponible") ||
            lower.contains("saldo:") ||
            lower.contains("billetera") ||
            lower.contains("carteira") ||
            lower.contains("ganancias de hoy") ||
            lower.contains("ganancias del día") ||
            lower.contains("ganancias de la semana") ||
            lower.contains("ganancias de esta semana") ||
            lower.contains("resumen de ganancias") ||
            lower.contains("mis ganancias") ||
            lower.contains("ingresos de hoy") ||
            lower.contains("ganhos de hoje") ||
            lower.contains("ganhos da semana") ||
            lower.contains("total de hoy") ||
            lower.contains("total del día") ||
            lower.contains("ganado hoy") ||
            lower.contains("cuenta bancaria") ||
            lower.contains("transferir") ||
            lower.contains("retirar dinero") ||
            lower.contains("retirar fondos") ||
            lower.contains("detalles de ganancias") ||
            lower.contains("tiempo conectado") ||
            lower.contains("tiempo en línea") ||
            lower.contains("último viaje") ||
            lower.contains("ultimo viaje") ||
            lower.contains("desconectarse") ||
            lower.contains("ir a casa") ||
            lower.contains("mi cuenta") ||
            lower.contains("resumen") ||
            lower.contains("ganancias") ||
            lower.contains("recompensas") ||
            lower.contains("desafíos") ||
            lower.contains("desafios") ||
            Regex("""(?i)\b(?:hoy|total|ganancias|ingresos|saldo|billetera|semana|meta|ganado)\s*[:=\n]?\s*(?:ARS|USD|BRL|\$)\s*[0-9.,]+""").containsMatchIn(text) ||
            Regex("""(?i)(?:ARS|USD|BRL|\$)\s*[0-9.,]+\s*(?:hoy|total|en total|ganados|esta semana|al día|de hoy)\b""").containsMatchIn(text)
        ) {
            if (!hasActiveIncomingOfferAction) {
                return false
            }
        }

        // Strict rejection: Idle waiting on map without active offer card
        if (lower.contains("estás en línea") ||
            lower.contains("estas en linea") ||
            lower.contains("en línea") ||
            lower.contains("en linea") ||
            lower.contains("estás conectado") ||
            lower.contains("estas conectado") ||
            lower.contains("você está online") ||
            lower.contains("voce esta online") ||
            lower.contains("buscando viajes") ||
            lower.contains("buscando corridas") ||
            lower.contains("buscando solicitudes") ||
            lower.contains("sin conexión") ||
            lower.contains("desconectado") ||
            lower.contains("conectar") ||
            lower.contains("conectarse") ||
            lower.contains("preferencias de viaje") ||
            lower.contains("configuración de servicios")
        ) {
            if (!hasActiveIncomingOfferAction) {
                return false
            }
        }

        // Strict rejection: Dynamic Surge Map Pins / Heat zones without an active offer card
        // (e.g. Uber showing "+ARS 3,780", "+ARS 1,510", "Champagnat", "Pilar Sur" on map)
        val hasSurgeMapPins = lower.contains("+ars") || lower.contains("+$") || lower.contains("+ $") ||
                lower.contains("+usd") || lower.contains("+r$") ||
                lower.contains("alta demanda") || lower.contains("demanda alta")
        val hasOfferAction = lower.contains("me interesa") ||
                lower.contains("toca para aceptar") || lower.contains("toque para aceitar") ||
                lower.contains("desliza para aceptar") || lower.contains("deslize para aceitar") ||
                lower.contains("solicitud de viaje") || lower.contains("viaje disponible") ||
                lower.contains("nueva solicitud") || lower.contains("oferta del pasajero") ||
                lower.contains("oferta de viaje") || (lower.contains("aceptar") && (lower.contains("km") || lower.contains("min")))
        if (hasSurgeMapPins && !hasOfferAction) {
            return false
        }

        val isUberPackage = sourcePackage.contains("uber", ignoreCase = true)
        val isDiDiPackage = sourcePackage.contains("didi", ignoreCase = true) || sourcePackage.contains("taxis99", ignoreCase = true)
        val isCabifyPackage = sourcePackage.contains("cabify", ignoreCase = true)
        val isInDrivePackage = sourcePackage.contains("indrive", ignoreCase = true)

        // Uber may expose a complete request card without rendering a textual Accept action
        // or a destination. A product/service label is a card marker only when fare and
        // explicit trip metrics are also present; this avoids treating map labels as offers.
        val hasUberProductCardMarker = listOf(
            "uberx", "uber comfort", "uber flash", "uber moto", "uber black",
            "uber planet", "uber priority", "uber promo", "uber taxi", "uber green"
        ).any { lower.contains(it) }
        val hasFareAmount = Regex(
            """(?i)(?:ARS|USD|BRL|R\$|\$)\s*[0-9][0-9.,]*|[0-9][0-9.,]*\s*(?:ARS|USD|BRL)"""
        ).containsMatchIn(text)

        // Uber Authentic Incoming Offer Markers - explicit actions or a corroborated request card
        val hasUberAction = (hasUberProductCardMarker && hasExplicitTripMetrics && hasFareAmount) ||
                lower.contains("me interesa") ||
                lower.contains("toca para aceptar") ||
                lower.contains("toque para aceitar") ||
                lower.contains("desliza para aceptar") ||
                lower.contains("deslize para aceitar") ||
                lower.contains("radar de viajes") ||
                lower.contains("radar de viagens") ||
                lower.contains("radar de solicitud de viaje") ||
                lower.contains("exclusivo") ||
                lower.contains("juntos") ||
                lower.contains("solicitud de viaje") ||
                lower.contains("viaje disponible") ||
                lower.contains("nueva solicitud") ||
                (lower.contains("aceptar") && (lower.contains("km") || lower.contains("min")))

        val isUberOffer = hasUberAction && (
                lower.contains("uberx") ||
                lower.contains("uber comfort") ||
                lower.contains("uber flash") ||
                lower.contains("uber moto") ||
                lower.contains("uber black") ||
                lower.contains("uber planet") ||
                lower.contains("uber priority") ||
                lower.contains("uber promo") ||
                lower.contains("uber taxi") ||
                lower.contains("uber green") ||
                lower.contains("radar de viajes") ||
                lower.contains("radar de solicitud de viaje") ||
                lower.contains("me interesa") ||
                lower.contains("identidad digital verificada") ||
                lower.contains("exclusivo") ||
                lower.contains("juntos") ||
                isUberPackage
        )

        if (isUberOffer) return true

        // DiDi Authentic Incoming Offer Markers - STRICT: Must have incoming trip offer action
        val hasDiDiAction = lower.contains("accept") ||
                lower.contains("toca para aceptar") ||
                lower.contains("desliza para aceptar") ||
                lower.contains("aceptar por") ||
                lower.contains("poné tu precio") ||
                lower.contains("pone tu precio") ||
                lower.contains("centro de viajes") ||
                lower.contains("centro de solicitudes") ||
                (lower.contains("aceptar") && (lower.contains("km") || lower.contains("min") || lower.contains("recogida") || lower.contains("destino") || lower.contains("tarifa")))

        val isDiDiOffer = (lower.contains("tarifa base dinámica") ||
                lower.contains("tarifa base dinamica") ||
                lower.contains("poné tu precio") ||
                lower.contains("pone tu precio") ||
                lower.contains("rechazo permitido") ||
                lower.contains("aceptar por") ||
                lower.contains("99pop") ||
                lower.contains("99 motorista") ||
                lower.contains("centro de viajes") ||
                lower.contains("centro de solicitudes") ||
                lower.contains("tarjeta bancaria verificada") ||
                ((lower.contains("didi") || isDiDiPackage) && (lower.contains("solicitud de viaje") || lower.contains("solicitudes de viaje") || lower.contains("viaje disponible") || lower.contains("viajes disponibles") || lower.contains("nueva solicitud") || lower.contains("oferta de viaje") || lower.contains("solicitação de corrida") || lower.contains("nova corrida") || lower.contains("corrida disponível"))) ||
                (isDiDiPackage && hasDiDiAction) ||
                (lower.contains("accept") && (lower.contains("tarifa base dinámica") || lower.contains("tarifa base dinamica") || lower.contains("tarjeta bancaria verificada") || isDiDiPackage)))

        if (isDiDiOffer) return true

        // Cabify Authentic UI Markers - STRICT: Must be a genuine incoming ride or reservation offer and contain Cabify brand
        val isCabifyOffer = (lower.contains("cabify") || isCabifyPackage) && (
                lower.contains("solicitud de viaje") ||
                lower.contains("petición de viaje") ||
                lower.contains("peticion de viaje") ||
                lower.contains("nueva petición") ||
                lower.contains("nueva peticion") ||
                lower.contains("nueva solicitud") ||
                lower.contains("oferta de viaje") ||
                lower.contains("tienes una nueva reserva") ||
                lower.contains("reserva asignada") ||
                lower.contains("nueva reserva asignada") ||
                lower.contains("aceptar viaje") ||
                lower.contains("aceptar petición") ||
                lower.contains("aceptar peticion") ||
                lower.contains("aceptar reserva") ||
                lower.contains("cabify prioritario") ||
                lower.contains("cabify corporativo") ||
                lower.contains("cabify lite") ||
                lower.contains("cabify executive") ||
                lower.contains("cabify plus") ||
                lower.contains("cabify comfort") ||
                lower.contains("cabify envíos") ||
                lower.contains("cabify envios") ||
                lower.contains("cabify taxi") ||
                lower.contains("toca para aceptar") ||
                lower.contains("desliza para aceptar") ||
                (isCabifyPackage && (lower.contains("aceptar") || lower.contains("accept"))) ||
                (lower.contains("aceptar") && (lower.contains("km") || lower.contains("min") || lower.contains("origen") || lower.contains("destino") || lower.contains("trayecto")))
        )

        if (isCabifyOffer) return true

        // aRemo / inDrive Authentic UI Markers
        val isARemoPackage = sourcePackage.contains("aremo", ignoreCase = true) || sourcePackage.contains("indrive", ignoreCase = true)
        val isARemoOffer = lower.contains("aremo") ||
                lower.contains("a remo") ||
                lower.contains("oferta del pasajero") ||
                lower.contains("oferta do passageiro") ||
                lower.contains("contraoferta") ||
                lower.contains("subir oferta") ||
                ((lower.contains("aremo") || lower.contains("indrive")) && lower.contains("aceptar") && (lower.contains("km") || lower.contains("min"))) ||
                (isARemoPackage && (lower.contains("aceptar") || lower.contains("solicitud") || lower.contains("viaje") || lower.contains("km") || lower.contains("min")))

        if (isARemoOffer) return true

        return false
    }
}
