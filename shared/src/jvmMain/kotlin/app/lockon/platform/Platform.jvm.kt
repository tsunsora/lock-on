package app.lockon.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

actual fun encodePng(image: ImageBitmap): ByteArray =
    Image.makeFromBitmap(image.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes
        ?: error("Could not encode the image.")

actual fun imageBitmapOf(pixels: IntArray, width: Int, height: Int): ImageBitmap {
    // Skia wants bytes; BGRA on little-endian is the int's bytes in memory order.
    val bytes = ByteArray(pixels.size * 4)
    pixels.forEachIndexed { i, p ->
        bytes[i * 4] = p.toByte(); bytes[i * 4 + 1] = (p shr 8).toByte()
        bytes[i * 4 + 2] = (p shr 16).toByte(); bytes[i * 4 + 3] = (p ushr 24).toByte()
    }
    val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
    return Image.makeRaster(info, bytes, width * 4).toComposeImageBitmap()
}

actual val resizeHorizontalPointer: androidx.compose.ui.input.pointer.PointerIcon =
    androidx.compose.ui.input.pointer.PointerIcon(java.awt.Cursor(java.awt.Cursor.E_RESIZE_CURSOR))

actual val isMobile: Boolean = false

actual val systemColorsSource: String = System.getProperty("os.name").orEmpty().let { os ->
    when {
        os.startsWith("Windows") -> "From your Windows accent color"
        os.startsWith("Mac") -> "From your macOS accent color"
        else -> "From your system's accent color"
    }
}

actual fun fullWindowDialogProperties() = plainDialogProperties(usePlatformDefaultWidth = false)

actual fun plainDialogProperties(usePlatformDefaultWidth: Boolean, dismissible: Boolean) = androidx.compose.ui.window.DialogProperties(
    dismissOnBackPress = dismissible,
    dismissOnClickOutside = dismissible,
    usePlatformDefaultWidth = usePlatformDefaultWidth,
    scrimColor = androidx.compose.ui.graphics.Color.Transparent,
)

@androidx.compose.runtime.Composable
actual fun DialogFitsAboveKeyboard() = Unit

@androidx.compose.runtime.Composable
actual fun LightSystemBarIcons() = Unit

@androidx.compose.runtime.Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {}
