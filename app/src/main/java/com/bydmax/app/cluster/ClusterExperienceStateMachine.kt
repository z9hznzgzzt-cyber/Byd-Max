package com.bydmax.app.cluster

import com.bydmax.app.carplay.CompanionClusterTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Modo efetivo de renderização após considerar disponibilidade em tempo real do stream CarPlay. */
enum class ClusterRenderMode {
    PURE_MINIMAL,
    PURE_CLASSIC_ARC,
    DUAL_DASHBOARD,
    HYBRID_LIVE_MAP,
    HYBRID_FALLBACK_GAUGE,
    CARPLAY_LIVE_FULL,
    CARPLAY_FALLBACK_GAUGE,
}

/** Safe Area declarada ao Apple CarPlay para que informações vitais do mapa nunca fiquem atrás dos balões do HUD. */
data class CarPlayClusterSafeInsetsPercent(
    val leftPercent: Int,
    val topPercent: Int,
    val rightPercent: Int,
    val bottomPercent: Int,
) {
    fun toClusterTarget(widthPx: Int, heightPx: Int, displayId: Int = -1): CompanionClusterTarget =
        CompanionClusterTarget(
            displayId = displayId,
            widthPx = widthPx.coerceAtLeast(0),
            heightPx = heightPx.coerceAtLeast(0),
            fullScreenRccActive = true,
            safeLeftPx = (widthPx * leftPercent / 100).coerceAtLeast(0),
            safeTopPx = (heightPx * topPercent / 100).coerceAtLeast(0),
            safeRightPx = (widthPx * rightPercent / 100).coerceAtLeast(0),
            safeBottomPx = (heightPx * bottomPercent / 100).coerceAtLeast(0),
            requestedRoute = "NONE",
        )
}

/** Resultado determinístico de uma transição na máquina de estados dos temas do cluster. */
data class ClusterExperienceState(
    val activeSkin: ClusterSkinId = ClusterSkinId.MINIMAL,
    val renderMode: ClusterRenderMode = ClusterRenderMode.PURE_MINIMAL,
    val carPlayConnected: Boolean = false,
    val carPlayStreamActive: Boolean = false,
    val keepCarPlaySurfaceMounted: Boolean = false,
    val carPlaySafeAreaPercent: CarPlayClusterSafeInsetsPercent? = null,
    val fallbackBannerText: String? = null,
    val requiresSurfaceRecreation: Boolean = false,
    val autoContainerCommandsEmitted: List<Int> = emptyList(),
)

/**
 * Máquina de estados atômica para alternância em tempo real entre os temas do cluster
 * (`Minimalista`, `Clássico Digital`, `Híbrido` e `CarPlay`).
 *
 * Invariantes de segurança e fluidez:
 * - Nunca recria a `Surface` / `VirtualDisplay` nem destrói a `Presentation` ao trocar de tema.
 * - Nunca emite comandos `AutoContainer` (nem bloqueados nem `18 -> 0`) na troca de tema.
 * - Calcula a `Safe Area` exata para o Apple CarPlay não desenhar rota/marcador atrás dos balões.
 * - Aplica fallback gracioso imediato para o Mostrador Minimalista quando o CarPlay cair ou desconectar.
 */
class ClusterExperienceStateMachine(
    initialSkin: ClusterSkinId = ClusterSkinId.MINIMAL,
) {
    private val _state = MutableStateFlow(
        evaluate(
            activeSkin = initialSkin,
            carPlayConnected = false,
            carPlayStreamActive = false,
        ),
    )
    val state: StateFlow<ClusterExperienceState> = _state.asStateFlow()

    fun current(): ClusterExperienceState = _state.value

    fun transitionTo(
        targetSkin: ClusterSkinId,
        carPlayConnected: Boolean = _state.value.carPlayConnected,
        carPlayStreamActive: Boolean = _state.value.carPlayStreamActive,
    ): ClusterExperienceState {
        val next = evaluate(
            activeSkin = targetSkin,
            carPlayConnected = carPlayConnected,
            carPlayStreamActive = carPlayStreamActive,
        )
        _state.value = next
        return next
    }

    fun onCarPlayStateChanged(
        carPlayConnected: Boolean,
        carPlayStreamActive: Boolean,
    ): ClusterExperienceState {
        val next = evaluate(
            activeSkin = _state.value.activeSkin,
            carPlayConnected = carPlayConnected,
            carPlayStreamActive = carPlayStreamActive,
        )
        _state.value = next
        return next
    }

    companion object {
        /**
         * Safe Area do modo Híbrido:
         * - Esquerda (`36%`): protege o balão lateral de velocidade/potência/energia.
         * - Topo (`24%`): protege o balão superior de status/ícones e o balão de instrução Turn-by-Turn.
         */
        val HYBRID_SAFE_AREA = CarPlayClusterSafeInsetsPercent(
            leftPercent = 36,
            topPercent = 24,
            rightPercent = 4,
            bottomPercent = 6,
        )

        /**
         * Safe Area do modo CarPlay Tela Cheia:
         * - Topo (`22%`): protege o balão superior compacto de velocidade/marcha/ícones + instrução Turn-by-Turn.
         */
        val CARPLAY_FULL_SAFE_AREA = CarPlayClusterSafeInsetsPercent(
            leftPercent = 6,
            topPercent = 22,
            rightPercent = 6,
            bottomPercent = 6,
        )

        /** Safe Area do tema Dual (Normal): protege círculos laterais + balão superior de instrução (seta do carro desce livre). */
        val DUAL_NORMAL_SAFE_AREA = CarPlayClusterSafeInsetsPercent(
            leftPercent = 29,
            topPercent = 46,
            rightPercent = 29,
            bottomPercent = 12,
        )

        /** Safe Area do tema Dual (Modo Compacto): protege círculos laterais compactos + topo/instrução. */
        val DUAL_COMPACT_SAFE_AREA = CarPlayClusterSafeInsetsPercent(
            leftPercent = 18,
            topPercent = 42,
            rightPercent = 18,
            bottomPercent = 12,
        )

        fun safeAreaForSkin(
            skin: ClusterSkinId,
            dualCompactMode: Boolean = false,
        ): CarPlayClusterSafeInsetsPercent? = when (skin) {
            ClusterSkinId.CARPLAY_HYBRID -> HYBRID_SAFE_AREA
            ClusterSkinId.CARPLAY_FULL -> CARPLAY_FULL_SAFE_AREA
            ClusterSkinId.DUAL -> if (dualCompactMode) DUAL_COMPACT_SAFE_AREA else DUAL_NORMAL_SAFE_AREA
            ClusterSkinId.MINIMAL,
            ClusterSkinId.CLASSIC_ARC,
            -> null
        }

        fun evaluate(
            activeSkin: ClusterSkinId,
            carPlayConnected: Boolean,
            carPlayStreamActive: Boolean,
            dualCompactMode: Boolean = false,
        ): ClusterExperienceState {
            val hasLiveCarPlay = carPlayConnected && carPlayStreamActive
            val renderMode = when (activeSkin) {
                ClusterSkinId.MINIMAL -> ClusterRenderMode.PURE_MINIMAL
                ClusterSkinId.CLASSIC_ARC -> ClusterRenderMode.PURE_CLASSIC_ARC
                ClusterSkinId.DUAL -> ClusterRenderMode.DUAL_DASHBOARD
                ClusterSkinId.CARPLAY_HYBRID -> if (hasLiveCarPlay) {
                    ClusterRenderMode.HYBRID_LIVE_MAP
                } else {
                    ClusterRenderMode.HYBRID_FALLBACK_GAUGE
                }
                ClusterSkinId.CARPLAY_FULL -> if (hasLiveCarPlay) {
                    ClusterRenderMode.CARPLAY_LIVE_FULL
                } else {
                    ClusterRenderMode.CARPLAY_FALLBACK_GAUGE
                }
            }
            val fallbackText = when (renderMode) {
                ClusterRenderMode.HYBRID_FALLBACK_GAUGE -> if (carPlayConnected) {
                    "Aguardando vídeo do mapa"
                } else {
                    "CarPlay desconectado"
                }
                ClusterRenderMode.CARPLAY_FALLBACK_GAUGE -> if (carPlayConnected) {
                    "Aguardando vídeo do CarPlay"
                } else {
                    "CarPlay desconectado"
                }
                else -> null
            }
            return ClusterExperienceState(
                activeSkin = activeSkin,
                renderMode = renderMode,
                carPlayConnected = carPlayConnected,
                carPlayStreamActive = carPlayStreamActive,
                keepCarPlaySurfaceMounted = activeSkin.usesCarPlayBackground,
                carPlaySafeAreaPercent = safeAreaForSkin(activeSkin, dualCompactMode),
                fallbackBannerText = fallbackText,
                requiresSurfaceRecreation = false,
                autoContainerCommandsEmitted = emptyList(),
            )
        }
    }
}
