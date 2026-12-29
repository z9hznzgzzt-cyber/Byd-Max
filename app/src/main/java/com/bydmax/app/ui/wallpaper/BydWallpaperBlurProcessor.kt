package com.bydmax.app.ui.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.roundToInt

/**
 * Pré-gerador único de cache de blur para 60 fps constantes no DiLink 3.0.
 *
 * Ao selecionar ou importar uma foto, gera **uma única vez** em background:
 * 1. `wallpaper_home_blur.jpg` — blur suave para `Início` (`~6 dp` percebidos).
 * 2. `wallpaper_deep_blur.jpg` — blur médio-forte para telas internas (`Configurações`, `Cluster`, `CarPlay`, `Bem-vindo`).
 *
 * Proíbe blur dinâmico em tempo real por frame.
 */
object BydWallpaperBlurProcessor {
    const val ORIGINAL_FILE_NAME = "wallpaper_custom.jpg"
    const val HOME_BLUR_FILE_NAME = "wallpaper_home_blur.jpg"
    const val DEEP_BLUR_FILE_NAME = "wallpaper_deep_blur.jpg"

    private const val MAX_ORIGINAL_SIDE_PX = 1280
    private const val HOME_BLUR_MAX_SIDE_PX = 320
    private const val HOME_BLUR_RADIUS = 5
    private const val HOME_BLUR_PASSES = 2
    private const val DEEP_BLUR_MAX_SIDE_PX = 160
    private const val DEEP_BLUR_RADIUS = 8
    private const val DEEP_BLUR_PASSES = 3

    data class CacheFiles(
        val original: File,
        val homeBlur: File,
        val deepBlur: File,
    )

    data class CachedBitmaps(
        val original: Bitmap,
        val homeBlur: Bitmap,
        val deepBlur: Bitmap,
    )

    fun filesIn(dir: File): CacheFiles = CacheFiles(
        original = File(dir, ORIGINAL_FILE_NAME),
        homeBlur = File(dir, HOME_BLUR_FILE_NAME),
        deepBlur = File(dir, DEEP_BLUR_FILE_NAME),
    )

    /**
     * Carrega um drawable embutido (`wp_*.webp`), gera os 2 caches de blur em disco e retorna os bitmaps.
     * Executado apenas uma vez ao trocar o preset em background (60 fps constantes no DiLink 3.0).
     */
    fun buildAndCacheFromDrawable(
        context: Context,
        @androidx.annotation.DrawableRes drawableRes: Int,
        cacheKey: String,
        targetDir: File = context.applicationContext.filesDir,
    ): CachedBitmaps? {
        val dir = File(targetDir, "wp_preset_$cacheKey")
        loadCachedOrRegenerate(dir)?.let { return it }
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        }
        val decoded = try {
            BitmapFactory.decodeResource(context.resources, drawableRes, opts)
        } catch (_: RuntimeException) {
            null
        } ?: return null
        val bounded = scaleDownKeepingAspect(decoded, MAX_ORIGINAL_SIDE_PX)
        if (bounded !== decoded) decoded.recycle()
        return try {
            buildAndPersistCache(bounded, dir)
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    /** Importa a imagem de uma URI de conteúdo, salva original + 2 caches borrados atomicamente. */
    @Throws(IOException::class)
    fun importAndCacheFromUri(
        context: Context,
        uri: Uri,
        targetDir: File = context.applicationContext.filesDir,
    ): CachedBitmaps {
        if ("content" != uri.scheme && "file" != uri.scheme) {
            throw IOException("Origem de imagem inválida")
        }
        val tempRaw = File.createTempFile("wp_raw_", ".tmp", context.cacheDir)
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Imagem indisponível")
            input.use { stream ->
                FileOutputStream(tempRaw).use { out ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                    }
                }
            }
            val original = decodeBounded(tempRaw, MAX_ORIGINAL_SIDE_PX)
                ?: throw IOException("Arquivo de imagem inválido")
            return buildAndPersistCache(original, targetDir)
        } finally {
            safeDelete(tempRaw)
        }
    }

    /**
     * Gera os 2 bitmaps borrados em cache a partir de [original] e grava os 3 arquivos atomicamente.
     */
    @Throws(IOException::class)
    fun buildAndPersistCache(
        original: Bitmap,
        targetDir: File,
    ): CachedBitmaps {
        if (!targetDir.exists()) targetDir.mkdirs()
        val files = filesIn(targetDir)
        val homeBlur = createBlurredBitmap(
            source = original,
            maxSidePx = HOME_BLUR_MAX_SIDE_PX,
            radius = HOME_BLUR_RADIUS,
            passes = HOME_BLUR_PASSES,
        )
        val deepBlur = createBlurredBitmap(
            source = original,
            maxSidePx = DEEP_BLUR_MAX_SIDE_PX,
            radius = DEEP_BLUR_RADIUS,
            passes = DEEP_BLUR_PASSES,
        )
        writeJpegAtomic(original, files.original, quality = 88)
        writeJpegAtomic(homeBlur, files.homeBlur, quality = 82)
        writeJpegAtomic(deepBlur, files.deepBlur, quality = 78)
        return CachedBitmaps(
            original = original,
            homeBlur = homeBlur,
            deepBlur = deepBlur,
        )
    }

    /**
     * Carrega os bitmaps pré-borrados do disco. Se os arquivos de blur faltarem mas o original existir,
     * regenera o cache uma única vez; se o original faltar ou estiver corrompido, retorna `null`
     * para disparar o fallback seguro sem tela preta.
     */
    fun loadCachedOrRegenerate(targetDir: File): CachedBitmaps? {
        val files = filesIn(targetDir)
        val original = decodeBounded(files.original, MAX_ORIGINAL_SIDE_PX) ?: return null
        val existingHome = decodeBounded(files.homeBlur, HOME_BLUR_MAX_SIDE_PX)
        val existingDeep = decodeBounded(files.deepBlur, DEEP_BLUR_MAX_SIDE_PX)
        if (existingHome != null && existingDeep != null) {
            return CachedBitmaps(
                original = original,
                homeBlur = existingHome,
                deepBlur = existingDeep,
            )
        }
        return try {
            val homeBlur = existingHome ?: createBlurredBitmap(
                source = original,
                maxSidePx = HOME_BLUR_MAX_SIDE_PX,
                radius = HOME_BLUR_RADIUS,
                passes = HOME_BLUR_PASSES,
            ).also { writeJpegAtomic(it, files.homeBlur, quality = 82) }
            val deepBlur = existingDeep ?: createBlurredBitmap(
                source = original,
                maxSidePx = DEEP_BLUR_MAX_SIDE_PX,
                radius = DEEP_BLUR_RADIUS,
                passes = DEEP_BLUR_PASSES,
            ).also { writeJpegAtomic(it, files.deepBlur, quality = 78) }
            CachedBitmaps(original = original, homeBlur = homeBlur, deepBlur = deepBlur)
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    /** Remove o arquivo original e os 2 caches de blur. */
    fun clearCache(targetDir: File) {
        val files = filesIn(targetDir)
        safeDelete(files.original)
        safeDelete(files.homeBlur)
        safeDelete(files.deepBlur)
    }

    /**
     * Cria um bitmap suavemente borrado usando downscale + box blur separável em memória.
     * Compatível com API 26+ (DiLink 3.0) sem `RenderEffect` nem RenderScript obsoleto.
     */
    internal fun createBlurredBitmap(
        source: Bitmap,
        maxSidePx: Int,
        radius: Int,
        passes: Int,
    ): Bitmap {
        val scaled = scaleDownKeepingAspect(source, maxSidePx)
        val argb = if (scaled.config == Bitmap.Config.ARGB_8888 && scaled.isMutable) {
            scaled
        } else {
            val copy = scaled.copy(Bitmap.Config.ARGB_8888, true)
            if (scaled !== source && scaled !== copy) scaled.recycle()
            copy
        }
        val width = argb.width
        val height = argb.height
        val pixels = IntArray(width * height)
        argb.getPixels(pixels, 0, width, 0, 0, width, height)
        boxBlurArgb(pixels, width, height, radius.coerceAtLeast(1), passes.coerceAtLeast(1))
        argb.setPixels(pixels, 0, width, 0, 0, width, height)
        return argb
    }

    /** Box blur separável puro em array ARGB (testável em JVM). */
    internal fun boxBlurArgb(
        pixels: IntArray,
        width: Int,
        height: Int,
        radius: Int,
        passes: Int,
    ) {
        if (width <= 1 || height <= 1 || radius <= 0) return
        val temp = IntArray(pixels.size)
        val window = radius * 2 + 1
        repeat(passes) {
            // Passo horizontal
            for (y in 0 until height) {
                val rowOffset = y * width
                var sumA = 0
                var sumR = 0
                var sumG = 0
                var sumB = 0
                for (dx in -radius..radius) {
                    val px = pixels[rowOffset + dx.coerceIn(0, width - 1)]
                    sumA += (px ushr 24) and 0xFF
                    sumR += (px ushr 16) and 0xFF
                    sumG += (px ushr 8) and 0xFF
                    sumB += px and 0xFF
                }
                for (x in 0 until width) {
                    temp[rowOffset + x] =
                        ((sumA / window) shl 24) or
                            ((sumR / window) shl 16) or
                            ((sumG / window) shl 8) or
                            (sumB / window)
                    val outPx = pixels[rowOffset + (x - radius).coerceIn(0, width - 1)]
                    val inPx = pixels[rowOffset + (x + radius + 1).coerceIn(0, width - 1)]
                    sumA += ((inPx ushr 24) and 0xFF) - ((outPx ushr 24) and 0xFF)
                    sumR += ((inPx ushr 16) and 0xFF) - ((outPx ushr 16) and 0xFF)
                    sumG += ((inPx ushr 8) and 0xFF) - ((outPx ushr 8) and 0xFF)
                    sumB += (inPx and 0xFF) - (outPx and 0xFF)
                }
            }
            // Passo vertical
            for (x in 0 until width) {
                var sumA = 0
                var sumR = 0
                var sumG = 0
                var sumB = 0
                for (dy in -radius..radius) {
                    val px = temp[dy.coerceIn(0, height - 1) * width + x]
                    sumA += (px ushr 24) and 0xFF
                    sumR += (px ushr 16) and 0xFF
                    sumG += (px ushr 8) and 0xFF
                    sumB += px and 0xFF
                }
                for (y in 0 until height) {
                    pixels[y * width + x] =
                        ((sumA / window) shl 24) or
                            ((sumR / window) shl 16) or
                            ((sumG / window) shl 8) or
                            (sumB / window)
                    val outPx = temp[(y - radius).coerceIn(0, height - 1) * width + x]
                    val inPx = temp[(y + radius + 1).coerceIn(0, height - 1) * width + x]
                    sumA += ((inPx ushr 24) and 0xFF) - ((outPx ushr 24) and 0xFF)
                    sumR += ((inPx ushr 16) and 0xFF) - ((outPx ushr 16) and 0xFF)
                    sumG += ((inPx ushr 8) and 0xFF) - ((outPx ushr 8) and 0xFF)
                    sumB += (inPx and 0xFF) - (outPx and 0xFF)
                }
            }
        }
    }

    internal fun decodeBounded(file: File, maxSidePx: Int): Bitmap? {
        if (!file.exists() || !file.isFile || file.length() <= 0L) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        readWithOptions(file, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inJustDecodeBounds = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inSampleSize = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / inSampleSize >= maxSidePx * 2) {
                inSampleSize *= 2
            }
        }
        val decoded = readWithOptions(file, opts) ?: return null
        return scaleDownKeepingAspect(decoded, maxSidePx)
    }

    private fun readWithOptions(file: File, opts: BitmapFactory.Options): Bitmap? = try {
        FileInputStream(file).use { input: InputStream ->
            BitmapFactory.decodeStream(input, null, opts)
        }
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null
    }

    private fun scaleDownKeepingAspect(source: Bitmap, maxSidePx: Int): Bitmap {
        val longest = maxOf(source.width, source.height).coerceAtLeast(1)
        val scale = (maxSidePx.toFloat() / longest.toFloat()).coerceAtMost(1f)
        if (scale >= 0.999f) return source
        val targetW = (source.width * scale).roundToInt().coerceAtLeast(1)
        val targetH = (source.height * scale).roundToInt().coerceAtLeast(1)
        val result = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        Canvas(result).drawBitmap(
            source,
            null,
            Rect(0, 0, targetW, targetH),
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
        return result
    }

    @Throws(IOException::class)
    private fun writeJpegAtomic(bitmap: Bitmap, dest: File, quality: Int) {
        val parent = dest.parentFile ?: throw IOException("Diretório inválido")
        if (!parent.exists()) parent.mkdirs()
        val temp = File.createTempFile("wp_cache_", ".tmp", parent)
        try {
            FileOutputStream(temp).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
                    throw IOException("Falha ao salvar cache do papel de parede")
                }
                out.fd.sync()
            }
            try {
                Files.move(
                    temp.toPath(),
                    dest.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (err: Throwable) {
            safeDelete(temp)
            throw err
        }
    }

    private fun safeDelete(file: File) {
        try {
            if (file.exists()) file.delete()
        } catch (_: SecurityException) {
            // Ignora falha de limpeza em cache temporário.
        }
    }
}
