package com.personal.timestation.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val PressAlpha = 0.10f
private const val ReleaseDurationMillis = 90

/** 保留按钮矩形触发效果，抬手后快速淡出。 */
internal object QuickPressIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        QuickPressNode(interactionSource)

    override fun equals(other: Any?): Boolean = this === other
    override fun hashCode(): Int = System.identityHashCode(this)
}

private class QuickPressNode(
    private val interactionSource: InteractionSource,
) : Modifier.Node(), DrawModifierNode {
    private val presses = mutableSetOf<PressInteraction.Press>()
    private var releaseJob: Job? = null
    private var pressAlpha by mutableFloatStateOf(0f)
    private var focused by mutableStateOf(false)
    private var hovered by mutableStateOf(false)

    override fun onAttach() {
        coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        presses.add(interaction)
                        releaseJob?.cancel()
                        pressAlpha = PressAlpha
                    }
                    is PressInteraction.Release -> finishPress(interaction.press)
                    is PressInteraction.Cancel -> finishPress(interaction.press)
                    is FocusInteraction.Focus -> focused = true
                    is FocusInteraction.Unfocus -> focused = false
                    is HoverInteraction.Enter -> hovered = true
                    is HoverInteraction.Exit -> hovered = false
                }
            }
        }
    }

    private fun finishPress(press: PressInteraction.Press) {
        if (!presses.remove(press) || presses.isNotEmpty()) return
        releaseJob = coroutineScope.launch {
            animate(
                initialValue = pressAlpha,
                targetValue = 0f,
                animationSpec = tween(durationMillis = ReleaseDurationMillis, easing = LinearEasing),
            ) { alpha, _ -> pressAlpha = alpha }
        }
    }

    override fun onDetach() {
        presses.clear()
        releaseJob = null
        pressAlpha = 0f
        focused = false
        hovered = false
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val alpha = maxOf(pressAlpha, if (focused) 0.10f else 0f, if (hovered) 0.06f else 0f)
        if (alpha > 0f) drawRect(Color.Black.copy(alpha = alpha))
    }
}
