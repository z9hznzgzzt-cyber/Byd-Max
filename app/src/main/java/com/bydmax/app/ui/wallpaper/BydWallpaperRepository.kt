package com.bydmax.app.ui.wallpaper

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import com.bydmax.app.ui.theme.LocalBydDarkTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Contrato de persistência testável em JVM pura. */
interface BydWallpaperPreferencesStore {
    fun loadPreset(): BydWallpaperPreset
    fun savePreset(preset: BydWallpaperPreset)
    fun loadSourceType(): BydWallpaperSourceType
    fun saveSourceType(sourceType: BydWallpaperSourceType)
    fun loadBlurInnerScreens(): Boolean
    fun saveBlurInnerScreens(enabled: Boolean)
}

class InMemoryBydWallpaperPreferencesStore(
    private var preset: BydWallpaperPreset = BydWallpaperPreset.DEFAULT,
    private var sourceType: BydWallpaperSourceType = BydWallpaperSourceType.PRESET,
    private var blurInnerScreens: Boolean = true,
) : BydWallpaperPreferencesStore {
    override fun loadPreset(): BydWallpaperPreset = preset
    override fun savePreset(preset: BydWallpaperPreset) { this.preset = preset }
    override fun loadSourceType(): BydWallpaperSourceType = sourceType
    override fun saveSourceType(sourceType: BydWallpaperSourceType) { this.sourceType = sourceType }
    override fun loadBlurInnerScreens(): Boolean = blurInnerScreens
    override fun saveBlurInnerScreens(enabled: Boolean) { this.blurInnerScreens = enabled }
}

class SharedPrefsBydWallpaperPreferencesStore(
    private val prefs: SharedPreferences,
) : BydWallpaperPreferencesStore {
    override fun loadPreset(): BydWallpaperPreset =
        BydWallpaperPreset.fromId(prefs.getString(KEY_PRESET, BydWallpaperPreset.DEFAULT.id))

    override fun savePreset(preset: BydWallpaperPreset) {
        prefs.edit().putString(KEY_PRESET, preset.id).apply()
    }

    override fun loadSourceType(): BydWallpaperSourceType =
        BydWallpaperSourceType.fromId(prefs.getString(KEY_SOURCE_TYPE, BydWallpaperSourceType.PRESET.id))

    override fun saveSourceType(sourceType: BydWallpaperSourceType) {
        prefs.edit().putString(KEY_SOURCE_TYPE, sourceType.id).apply()
    }

    override fun loadBlurInnerScreens(): Boolean =
        prefs.getBoolean(KEY_BLUR_INNER_SCREENS, true)

    override fun saveBlurInnerScreens(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BLUR_INNER_SCREENS, enabled).apply()
    }

    companion object {
        const val PREFS_NAME = "bydmax_wallpaper_prefs"
        private const val KEY_PRESET = "preset"
        private const val KEY_SOURCE_TYPE = "source_type"
        private const val KEY_BLUR_INNER_SCREENS = "blur_inner_screens"
    }
}

@Immutable
data class ResolvedWallpaperBackdrop(
    val bitmap: ImageBitmap? = null,
    val gradientColors: List<Color>? = null,
    val deepBlurVeil: Boolean = false,
    val fallbackDrawableRes: Int? = null,
)

/**
 * Repositório global de papel de parede e cache duplo de blur (60 fps).
 * Pré-gera em background os 2 bitmaps borrados tanto para fotos importadas
 * quanto para os 4 drawables WebP reais (`Aurora`, `Costa`, `Estúdio`, `Praia`).
 */
class BydWallpaperRepository(
    private val store: BydWallpaperPreferencesStore,
    private val cacheDir: File?,
    private val executor: ExecutorService? = null,
) {
    private val _state = MutableStateFlow(
        BydWallpaperState(
            preset = store.loadPreset(),
            sourceType = store.loadSourceType(),
            blurInnerScreens = store.loadBlurInnerScreens(),
            hasCustomImage = cacheDir?.let { BydWallpaperBlurProcessor.filesIn(it).original.exists() } ?: false,
        ),
    )
    val state: StateFlow<BydWallpaperState> = _state.asStateFlow()

    private val _bitmaps = MutableStateFlow(BydWallpaperBitmaps())
    val bitmaps: StateFlow<BydWallpaperBitmaps> = _bitmaps.asStateFlow()

    private val memoryCache = ConcurrentHashMap<String, BydWallpaperBitmaps>()

    @Volatile
    private var loadedCustomFromDisk = false

    fun selectPreset(preset: BydWallpaperPreset, context: Context? = null) {
        store.savePreset(preset)
        store.saveSourceType(BydWallpaperSourceType.PRESET)
        val cached = memoryCache[preset.id]
        if (preset == BydWallpaperPreset.PURO) {
            _bitmaps.value = BydWallpaperBitmaps(cacheKey = preset.id)
        } else if (cached != null) {
            _bitmaps.value = cached
        }
        _state.value = _state.value.copy(
            preset = preset,
            sourceType = BydWallpaperSourceType.PRESET,
            lastError = null,
            revision = _state.value.revision + 1,
        )
        if (context != null && preset.drawableRes != null && cached == null) {
            ensurePresetCached(context, preset)
        }
    }

    fun setBlurInnerScreens(enabled: Boolean) {
        store.saveBlurInnerScreens(enabled)
        _state.value = _state.value.copy(
            blurInnerScreens = enabled,
            revision = _state.value.revision + 1,
        )
    }

    fun clearError() {
        if (_state.value.lastError != null) {
            _state.value = _state.value.copy(lastError = null)
        }
    }

    /** Pré-carrega/gera em background os 2 bitmaps borrados de um preset WebP real. */
    fun ensurePresetCached(context: Context, preset: BydWallpaperPreset = _state.value.preset) {
        val drawableRes = preset.drawableRes ?: return
        val current = _state.value
        if (current.sourceType != BydWallpaperSourceType.PRESET || current.preset != preset) return
        memoryCache[preset.id]?.let { hit ->
            if (_bitmaps.value.cacheKey != preset.id) _bitmaps.value = hit
            return
        }
        val appContext = context.applicationContext
        val dir = cacheDir ?: appContext.filesDir
        runBackground {
            val generated = BydWallpaperBlurProcessor.buildAndCacheFromDrawable(
                context = appContext,
                drawableRes = drawableRes,
                cacheKey = preset.id.lowercase(),
                targetDir = dir,
            ) ?: return@runBackground
            val entry = BydWallpaperBitmaps(
                homeBlur = generated.homeBlur.asImageBitmap(),
                deepBlur = generated.deepBlur.asImageBitmap(),
                original = generated.original.asImageBitmap(),
                cacheKey = preset.id,
            )
            memoryCache[preset.id] = entry
            val latest = _state.value
            if (latest.sourceType == BydWallpaperSourceType.PRESET && latest.preset == preset) {
                _bitmaps.value = entry
            }
        }
    }

    /**
     * Garante que uma imagem customizada previamente escolhida seja carregada do cache pré-borrado.
     * Se tiver sido apagada ou corrompida, executa fallback automático para o papel padrão.
     */
    fun ensureCustomLoaded() {
        val current = _state.value
        if (current.sourceType != BydWallpaperSourceType.CUSTOM_IMAGE) return
        if (loadedCustomFromDisk && _bitmaps.value.cacheKey == KEY_CUSTOM &&
            _bitmaps.value.homeBlur != null && _bitmaps.value.deepBlur != null
        ) {
            return
        }
        val dir = cacheDir ?: run {
            applyFallback()
            return
        }
        runBackground {
            val cached = BydWallpaperBlurProcessor.loadCachedOrRegenerate(dir)
            if (cached == null) {
                applyFallback()
            } else {
                loadedCustomFromDisk = true
                val entry = BydWallpaperBitmaps(
                    homeBlur = cached.homeBlur.asImageBitmap(),
                    deepBlur = cached.deepBlur.asImageBitmap(),
                    original = cached.original.asImageBitmap(),
                    cacheKey = KEY_CUSTOM,
                )
                memoryCache[KEY_CUSTOM] = entry
                _bitmaps.value = entry
                _state.value = _state.value.copy(
                    hasCustomImage = true,
                    sourceType = BydWallpaperSourceType.CUSTOM_IMAGE,
                    lastError = null,
                    revision = _state.value.revision + 1,
                )
            }
        }
    }

    /** Importa imagem da galeria do carro em background, gera 2 caches de blur e ativa imediatamente. */
    fun importPhoto(context: Context, uri: Uri, onComplete: ((Boolean) -> Unit)? = null) {
        val appContext = context.applicationContext
        val dir = cacheDir ?: appContext.filesDir
        _state.value = _state.value.copy(busy = true, lastError = null)
        runBackground {
            try {
                val cached = BydWallpaperBlurProcessor.importAndCacheFromUri(appContext, uri, dir)
                loadedCustomFromDisk = true
                store.saveSourceType(BydWallpaperSourceType.CUSTOM_IMAGE)
                val entry = BydWallpaperBitmaps(
                    homeBlur = cached.homeBlur.asImageBitmap(),
                    deepBlur = cached.deepBlur.asImageBitmap(),
                    original = cached.original.asImageBitmap(),
                    cacheKey = KEY_CUSTOM,
                )
                memoryCache[KEY_CUSTOM] = entry
                _bitmaps.value = entry
                _state.value = _state.value.copy(
                    sourceType = BydWallpaperSourceType.CUSTOM_IMAGE,
                    hasCustomImage = true,
                    busy = false,
                    lastError = null,
                    revision = _state.value.revision + 1,
                )
                onComplete?.invoke(true)
            } catch (_: IOException) {
                applyFallback()
                onComplete?.invoke(false)
            } catch (_: SecurityException) {
                applyFallback()
                onComplete?.invoke(false)
            } catch (_: RuntimeException) {
                applyFallback()
                onComplete?.invoke(false)
            }
        }
    }

    /** Fallback seguro acionável em testes ou erro de leitura de disco. */
    fun applyFallback() {
        cacheDir?.let { BydWallpaperBlurProcessor.clearCache(it) }
        loadedCustomFromDisk = false
        memoryCache.remove(KEY_CUSTOM)
        _bitmaps.value = BydWallpaperBitmaps(cacheKey = BydWallpaperPreset.DEFAULT.id)
        store.savePreset(BydWallpaperPreset.DEFAULT)
        store.saveSourceType(BydWallpaperSourceType.PRESET)
        _state.value = resolveWallpaperAfterLoadFailure(_state.value)
    }

    fun resolveBackdrop(
        darkTheme: Boolean,
        isInnerScreen: Boolean,
        currentState: BydWallpaperState = _state.value,
        currentBitmaps: BydWallpaperBitmaps = _bitmaps.value,
    ): ResolvedWallpaperBackdrop {
        val useDeepVeil = shouldApplyInnerScreenBlur(
            isInnerScreen = isInnerScreen,
            blurInnerScreens = currentState.blurInnerScreens,
        )
        if (!currentState.isCustomActive && currentState.preset == BydWallpaperPreset.PURO) {
            return ResolvedWallpaperBackdrop(
                bitmap = null,
                gradientColors = null,
                deepBlurVeil = false,
                fallbackDrawableRes = null,
            )
        }
        val expectedKey = if (currentState.isCustomActive) KEY_CUSTOM else currentState.preset.id
        val matchingBitmaps = if (currentBitmaps.cacheKey == expectedKey) currentBitmaps else memoryCache[expectedKey]
        if (matchingBitmaps != null) {
            val chosen = when {
                isInnerScreen && currentState.blurInnerScreens -> matchingBitmaps.deepBlur ?: matchingBitmaps.homeBlur
                isInnerScreen && !currentState.blurInnerScreens -> matchingBitmaps.original ?: matchingBitmaps.homeBlur
                else -> matchingBitmaps.homeBlur ?: matchingBitmaps.deepBlur
            }
            if (chosen != null) {
                return ResolvedWallpaperBackdrop(
                    bitmap = chosen,
                    gradientColors = null,
                    deepBlurVeil = useDeepVeil,
                )
            }
        }
        return ResolvedWallpaperBackdrop(
            bitmap = null,
            gradientColors = presetWallpaperColors(currentState.preset, darkTheme),
            deepBlurVeil = useDeepVeil,
            fallbackDrawableRes = if (!currentState.isCustomActive) currentState.preset.drawableRes else null,
        )
    }

    private fun runBackground(block: () -> Unit) {
        val exec = executor
        if (exec != null) {
            exec.execute(block)
        } else {
            block()
        }
    }

    companion object {
        private const val KEY_CUSTOM = "__CUSTOM__"
        private val lock = Any()

        @Volatile
        private var instance: BydWallpaperRepository? = null

        @JvmStatic
        fun shared(context: Context): BydWallpaperRepository {
            val existing = instance
            if (existing != null) return existing
            return synchronized(lock) {
                val app = context.applicationContext
                val prefs = app.getSharedPreferences(
                    SharedPrefsBydWallpaperPreferencesStore.PREFS_NAME,
                    Context.MODE_PRIVATE,
                )
                val worker = Executors.newSingleThreadExecutor { runnable ->
                    Thread(runnable, "bydmax-wallpaper-cache").apply {
                        isDaemon = true
                        priority = Thread.MIN_PRIORITY + 1
                    }
                }
                instance ?: BydWallpaperRepository(
                    store = SharedPrefsBydWallpaperPreferencesStore(prefs),
                    cacheDir = app.filesDir,
                    executor = worker,
                ).also {
                    if (it.state.value.sourceType == BydWallpaperSourceType.CUSTOM_IMAGE) {
                        it.ensureCustomLoaded()
                    } else {
                        it.ensurePresetCached(app, it.state.value.preset)
                    }
                    instance = it
                }
            }
        }

        internal fun resetForTests() {
            synchronized(lock) {
                instance = null
            }
        }
    }
}

/** Compatibilidade de propriedade nomeada `customOriginal` para testes existentes. */
val BydWallpaperBitmaps.customOriginal: ImageBitmap?
    get() = original

/**
 * Helper Compose preview-safe para obter o fundo global borrado e véu do tema atual.
 */
@Composable
fun rememberGlobalWallpaperBackdrop(
    isInnerScreen: Boolean,
    darkTheme: Boolean = LocalBydDarkTheme.current,
): ResolvedWallpaperBackdrop {
    if (LocalInspectionMode.current) {
        return ResolvedWallpaperBackdrop(
            bitmap = null,
            gradientColors = presetWallpaperColors(BydWallpaperPreset.DEFAULT, darkTheme),
            deepBlurVeil = isInnerScreen,
            fallbackDrawableRes = BydWallpaperPreset.DEFAULT.drawableRes,
        )
    }
    val context = LocalContext.current
    val repo = remember(context) { BydWallpaperRepository.shared(context) }
    val state by repo.state.collectAsState()
    val bitmaps by repo.bitmaps.collectAsState()
    LaunchedEffect(state.preset, state.sourceType) {
        if (state.sourceType == BydWallpaperSourceType.CUSTOM_IMAGE) {
            repo.ensureCustomLoaded()
        } else {
            repo.ensurePresetCached(context, state.preset)
        }
    }
    return remember(state, bitmaps, darkTheme, isInnerScreen) {
        repo.resolveBackdrop(
            darkTheme = darkTheme,
            isInnerScreen = isInnerScreen,
            currentState = state,
            currentBitmaps = bitmaps,
        )
    }
}
