package dev.counterproof.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import dev.counterproof.app.presentation.components.brand.CounterproofLogo
import dev.counterproof.app.presentation.theme.CounterproofFonts
import java.awt.Cursor
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.MouseInfo
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.Window

/** Height of the dark custom title bar that replaces the native (white) title bar and Swing menu bar. */
internal val TITLE_BAR_HEIGHT = 34.dp

/** One entry of the title bar's File menu. */
internal class FileMenuAction(val label: String, val onClick: () -> Unit)

/**
 * Window placement for the frameless window: maximize fills the monitor's work area (never under the taskbar),
 * fullscreen goes edge to edge and comes back to whatever placement it left.
 */
internal class DesktopWindowController(private val state: WindowState) {
    private var beforeFullscreen: WindowPlacement = WindowPlacement.Maximized
    private var window: Frame? = null

    val isFullscreen: Boolean get() = state.placement == WindowPlacement.Fullscreen
    val isMaximized: Boolean get() = state.placement == WindowPlacement.Maximized

    /**
     * An undecorated frame maximized by Windows covers the taskbar; pinning [Frame.setMaximizedBounds] to the work area
     * first keeps it clear. Re-maximizes once if the initial maximize already happened with the old bounds.
     */
    fun attach(frame: Frame) {
        window = frame
        frame.maximizedBounds = workArea(frame)
        if (isMaximized && frame.bounds != frame.maximizedBounds) {
            frame.extendedState = Frame.NORMAL
            frame.extendedState = Frame.MAXIMIZED_BOTH
        }
    }

    fun minimize() {
        state.isMinimized = true
    }

    fun toggleMaximize() {
        if (isFullscreen) return
        if (isMaximized) {
            state.placement = WindowPlacement.Floating
        } else {
            window?.let { it.maximizedBounds = workArea(it) }
            state.placement = WindowPlacement.Maximized
        }
    }

    fun toggleFullscreen() {
        if (isFullscreen) {
            if (beforeFullscreen == WindowPlacement.Maximized) window?.let { it.maximizedBounds = workArea(it) }
            state.placement = beforeFullscreen
        } else {
            beforeFullscreen = state.placement
            state.placement = WindowPlacement.Fullscreen
        }
    }

    private fun workArea(frame: Window): Rectangle {
        val environment = GraphicsEnvironment.getLocalGraphicsEnvironment()
        val config = frame.graphicsConfiguration
        if (config == null || config.device == environment.defaultScreenDevice) return environment.maximumWindowBounds
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(config)
        val screen = config.bounds
        return Rectangle(
            screen.x + insets.left,
            screen.y + insets.top,
            screen.width - insets.left - insets.right,
            screen.height - insets.top - insets.bottom,
        )
    }
}

/**
 * The frameless window's chrome around [content]: the 34 dp title bar on top (hidden in fullscreen, where it slides
 * back while the pointer rests on the top edge), a hairline border and edge/corner resize handles when floating.
 */
@Composable
internal fun FrameWindowScope.DesktopChrome(
    controller: DesktopWindowController,
    title: String,
    fileActions: List<FileMenuAction>,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    val floating = !controller.isFullscreen && !controller.isMaximized
    Box(
        Modifier
            .fillMaxSize()
            .background(ChromeColors.Canvas)
            .then(if (floating) Modifier.border(1.dp, ChromeColors.Divider) else Modifier),
    ) {
        if (controller.isFullscreen) {
            Box(Modifier.fillMaxSize()) { content() }
            FullscreenRevealBar(controller, title, fileActions, onClose)
        } else {
            Column(Modifier.fillMaxSize()) {
                DesktopTitleBar(controller, title, fileActions, onClose)
                Box(Modifier.fillMaxWidth().weight(1f)) { content() }
            }
        }
        if (floating) ResizeHandles()
    }
}

/** In fullscreen the bar is out of the shot; resting the pointer on the top edge brings it back until it leaves. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun FrameWindowScope.FullscreenRevealBar(
    controller: DesktopWindowController,
    title: String,
    fileActions: List<FileMenuAction>,
    onClose: () -> Unit,
) {
    var revealed by remember { mutableStateOf(false) }
    if (revealed) {
        Box(Modifier.fillMaxWidth().onPointerEvent(PointerEventType.Exit) { revealed = false }) {
            DesktopTitleBar(controller, title, fileActions, onClose)
        }
    } else {
        Box(
            Modifier
                .fillMaxWidth()
                .height(REVEAL_STRIP)
                .onPointerEvent(PointerEventType.Enter) { revealed = true },
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun FrameWindowScope.DesktopTitleBar(
    controller: DesktopWindowController,
    title: String,
    fileActions: List<FileMenuAction>,
    onClose: () -> Unit,
) {
    val sans = CounterproofFonts.sans
    Column(Modifier.fillMaxWidth().height(TITLE_BAR_HEIGHT).background(ChromeColors.Canvas)) {
        Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.padding(start = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CounterproofLogo(Modifier.size(18.dp))
                FileMenuButton(fileActions, sans)
            }
            // Everything between the menu and the window controls drags the window; a double-click maximizes.
            WindowDraggableArea(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onPointerEvent(PointerEventType.Press) { event ->
                        if ((event.awtEventOrNull?.clickCount ?: 0) == 2) controller.toggleMaximize()
                    },
            ) {
                Box(Modifier.fillMaxSize().padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                    BasicText(
                        text = title,
                        style = TextStyle(color = ChromeColors.TextMuted, fontFamily = sans, fontWeight = FontWeight.Medium, fontSize = 12.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            WindowControl(
                description = if (controller.isFullscreen) "Exit full screen (F11)" else "Full screen (F11)",
                onClick = controller::toggleFullscreen,
            ) { color -> drawFullscreenGlyph(color, exit = controller.isFullscreen) }
            if (!controller.isFullscreen) {
                WindowControl(description = "Minimize", onClick = controller::minimize) { color -> drawMinimizeGlyph(color) }
                WindowControl(
                    description = if (controller.isMaximized) "Restore" else "Maximize",
                    onClick = controller::toggleMaximize,
                ) { color -> drawMaximizeGlyph(color, restore = controller.isMaximized) }
            }
            WindowControl(description = "Close", onClick = onClose, hoverBackground = ChromeColors.Coral, hoverTint = Color.White) { color ->
                drawCloseGlyph(color)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(ChromeColors.Divider))
    }
}

@Composable
private fun FileMenuButton(actions: List<FileMenuAction>, sans: FontFamily) {
    var open by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box {
        Box(
            Modifier
                .height(24.dp)
                .background(if (hovered || open) ChromeColors.Hover else Color.Transparent, RoundedCornerShape(6.dp))
                .hoverable(interaction)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button) { open = !open }
                .padding(horizontal = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                text = "File",
                style = TextStyle(color = ChromeColors.Text, fontFamily = sans, fontWeight = FontWeight.Medium, fontSize = 12.sp),
            )
        }
        if (open) {
            Popup(
                offset = IntOffset(0, 28),
                onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true),
            ) {
                Column(
                    Modifier
                        .widthIn(min = 200.dp)
                        .background(ChromeColors.Popup, RoundedCornerShape(8.dp))
                        .border(1.dp, ChromeColors.Divider, RoundedCornerShape(8.dp))
                        .padding(4.dp),
                ) {
                    for (action in actions) {
                        MenuItem(action.label, sans) {
                            open = false
                            action.onClick()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuItem(label: String, sans: FontFamily, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier
            .fillMaxWidth()
            .height(30.dp)
            .background(if (hovered) ChromeColors.Hover else Color.Transparent, RoundedCornerShape(5.dp))
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicText(text = label, style = TextStyle(color = ChromeColors.Text, fontFamily = sans, fontWeight = FontWeight.Medium, fontSize = 12.sp))
    }
}

@Composable
private fun WindowControl(
    description: String,
    onClick: () -> Unit,
    hoverBackground: Color = ChromeColors.Hover,
    hoverTint: Color = ChromeColors.Text,
    glyph: DrawScope.(Color) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val tint = if (hovered) hoverTint else ChromeColors.TextMuted
    Box(
        Modifier
            .width(46.dp)
            .fillMaxHeight()
            .background(if (hovered) hoverBackground else Color.Transparent)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Spacer(Modifier.size(10.dp).drawBehind { glyph(tint) })
    }
}

private fun DrawScope.glyphStroke(): Stroke = Stroke(width = 1.dp.toPx())

private fun DrawScope.drawMinimizeGlyph(color: Color) {
    val y = size.height / 2f
    drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
}

private fun DrawScope.drawMaximizeGlyph(color: Color, restore: Boolean) {
    if (!restore) {
        drawRect(color, style = glyphStroke())
        return
    }
    val inset = size.width * 0.25f
    val back = size.width - inset
    drawRect(color, topLeft = Offset(0f, inset), size = Size(back, back), style = glyphStroke())
    drawLine(color, Offset(inset, inset), Offset(inset, 0f), strokeWidth = 1.dp.toPx())
    drawLine(color, Offset(inset, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx())
    drawLine(color, Offset(size.width, 0f), Offset(size.width, back), strokeWidth = 1.dp.toPx())
    drawLine(color, Offset(size.width, back), Offset(back, back), strokeWidth = 1.dp.toPx())
}

private fun DrawScope.drawCloseGlyph(color: Color) {
    val w = 1.dp.toPx()
    drawLine(color, Offset.Zero, Offset(size.width, size.height), strokeWidth = w)
    drawLine(color, Offset(size.width, 0f), Offset(0f, size.height), strokeWidth = w)
}

/** Four corner brackets pointing out (enter) or in (exit). */
private fun DrawScope.drawFullscreenGlyph(color: Color, exit: Boolean) {
    val w = 1.dp.toPx()
    val arm = size.width * 0.38f
    val max = size.width
    val corners = arrayOf(Offset(0f, 0f), Offset(max, 0f), Offset(0f, max), Offset(max, max))
    for (corner in corners) {
        val dx = if (corner.x == 0f) 1f else -1f
        val dy = if (corner.y == 0f) 1f else -1f
        val tip = if (exit) Offset(corner.x + dx * arm, corner.y + dy * arm) else corner
        val hx = if (exit) -dx else dx
        val hy = if (exit) -dy else dy
        drawLine(color, tip, Offset(tip.x + hx * arm, tip.y), strokeWidth = w)
        drawLine(color, tip, Offset(tip.x, tip.y + hy * arm), strokeWidth = w)
    }
}

/** Which window edges a resize handle moves. */
private enum class ResizeEdge(val left: Boolean, val top: Boolean, val right: Boolean, val bottom: Boolean, val cursor: Int) {
    Left(true, false, false, false, Cursor.W_RESIZE_CURSOR),
    Top(false, true, false, false, Cursor.N_RESIZE_CURSOR),
    Right(false, false, true, false, Cursor.E_RESIZE_CURSOR),
    Bottom(false, false, false, true, Cursor.S_RESIZE_CURSOR),
    TopLeft(true, true, false, false, Cursor.NW_RESIZE_CURSOR),
    TopRight(false, true, true, false, Cursor.NE_RESIZE_CURSOR),
    BottomLeft(true, false, false, true, Cursor.SW_RESIZE_CURSOR),
    BottomRight(false, false, true, true, Cursor.SE_RESIZE_CURSOR),
}

/** A frameless window has no OS resize border; these thin edge and corner strips stand in for it (floating only). */
@Composable
private fun FrameWindowScope.ResizeHandles() {
    Box(Modifier.fillMaxSize()) {
        val edge = RESIZE_EDGE
        val corner = RESIZE_CORNER
        ResizeHandle(ResizeEdge.Left, Modifier.align(Alignment.CenterStart).width(edge).fillMaxHeight())
        ResizeHandle(ResizeEdge.Right, Modifier.align(Alignment.CenterEnd).width(edge).fillMaxHeight())
        ResizeHandle(ResizeEdge.Top, Modifier.align(Alignment.TopCenter).height(edge).fillMaxWidth())
        ResizeHandle(ResizeEdge.Bottom, Modifier.align(Alignment.BottomCenter).height(edge).fillMaxWidth())
        ResizeHandle(ResizeEdge.TopLeft, Modifier.align(Alignment.TopStart).size(corner))
        ResizeHandle(ResizeEdge.TopRight, Modifier.align(Alignment.TopEnd).size(corner))
        ResizeHandle(ResizeEdge.BottomLeft, Modifier.align(Alignment.BottomStart).size(corner))
        ResizeHandle(ResizeEdge.BottomRight, Modifier.align(Alignment.BottomEnd).size(corner))
    }
}

@Composable
private fun FrameWindowScope.ResizeHandle(edge: ResizeEdge, modifier: Modifier) {
    Box(
        modifier
            .pointerHoverIcon(PointerIcon(Cursor(edge.cursor)))
            .pointerInput(edge) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val start = MouseInfo.getPointerInfo()?.location ?: return@awaitEachGesture
                    val origin = window.bounds
                    val min = window.minimumSize
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        val now = MouseInfo.getPointerInfo()?.location ?: break
                        val dx = now.x - start.x
                        val dy = now.y - start.y
                        var x = origin.x
                        var y = origin.y
                        var width = origin.width
                        var height = origin.height
                        if (edge.right) width = maxOf(min.width, origin.width + dx)
                        if (edge.bottom) height = maxOf(min.height, origin.height + dy)
                        if (edge.left) {
                            width = maxOf(min.width, origin.width - dx)
                            x = origin.x + origin.width - width
                        }
                        if (edge.top) {
                            height = maxOf(min.height, origin.height - dy)
                            y = origin.y + origin.height - height
                        }
                        window.setBounds(x, y, width, height)
                    }
                }
            },
    )
}

/** The workbench's own dark palette (bgCanvas #121215), so the chrome reads as part of the app. */
private object ChromeColors {
    val Canvas = Color(0xFF121215)
    val Popup = Color(0xFF1C1C21)
    val Hover = Color(0x14FFFFFF)
    val Divider = Color(0x14FFFFFF)
    val Text = Color(0xFFE7E8EC)
    val TextMuted = Color(0xFF8A94A3)
    val Coral = Color(0xFFF57E67)
}

private val REVEAL_STRIP: Dp = 4.dp
private val RESIZE_EDGE: Dp = 5.dp
private val RESIZE_CORNER: Dp = 10.dp
