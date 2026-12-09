package com.dinsplayer.app.features.player

/**
 * 4 Mode pemutaran video / streaming pada AOX Player:
 * 1. NORMAL: Video 2D standar pada PlayerView biasa.
 * 2. TOUCH: 360° interaktif dengan usapan jari (Touch Drag).
 * 3. MOTION: 360° otomatis mengikuti sensor giroskop/gerakan HP.
 * 4. VR_SPLIT: Mode Split-Screen stereoskopis (dua mata) untuk headset kacamata VR / Cardboard.
 */
enum class VrMode(
    val title: String,
    val subtitle: String,
    val description: String
) {
    NORMAL(
        title = "Normal (2D)",
        subtitle = "Tampilan Standar",
        description = "Mode datar standar dengan kontrol rasio aspek Fit/Fill/Zoom."
    ),
    TOUCH(
        title = "360° Sentuh",
        subtitle = "Navigasi Manual Jari",
        description = "Geser jari di layar untuk menjelajahi sudut pandang 360° secara manual."
    ),
    MOTION(
        title = "360° Sensor",
        subtitle = "Head Tracking Giroskop",
        description = "Sudut pandang bergerak otomatis mengikuti orientasi dan arah gerakan ponsel Anda."
    ),
    VR_SPLIT(
        title = "VR Split-Screen",
        subtitle = "Kacamata VR / Cardboard",
        description = "Layar terbagi dua (kiri & kanan) dengan pelacakan sensor untuk kacamata VR Box."
    );

    fun displayTitle(is360Detected: Boolean): String = if (is360Detected) {
        title
    } else {
        when (this) {
            NORMAL -> "Normal (2D)"
            TOUCH -> "Bioskop Sentuh"
            MOTION -> "Bioskop Sensor"
            VR_SPLIT -> "Bioskop VR Box"
        }
    }

    fun compactLabel(is360Detected: Boolean): String = when (this) {
        NORMAL -> if (is360Detected) "360°" else "2D"
        TOUCH -> if (is360Detected) "360° Sentuh" else "Sentuh"
        MOTION -> if (is360Detected) "360° Sensor" else "Sensor"
        VR_SPLIT -> if (is360Detected) "VR Split" else "VR Box"
    }

    fun displayDescription(is360Detected: Boolean): String = if (is360Detected) {
        description
    } else {
        when (this) {
            NORMAL -> "Tampilan datar standar dengan kontrol rasio Fit/Fill/Zoom."
            TOUCH -> "Layar lebar melengkung di ruang gelap. Geser jari untuk melihat sekitar."
            MOTION -> "Layar bioskop di ruang gelap yang mengikuti gerakan giroskop ponsel."
            VR_SPLIT -> "Tampilan bioskop stereo kiri & kanan untuk kacamata VR Box."
        }
    }
}
