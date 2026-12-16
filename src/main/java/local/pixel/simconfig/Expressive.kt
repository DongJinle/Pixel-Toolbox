@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package local.pixel.simconfig

import net.codex.nativeclone.R

import android.graphics.Typeface
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Uses the platform's expressive type (Google Sans Flex on Pixel), or heavier Roboto elsewhere. */
private fun TextStyle.system(name: String, weight: FontWeight): TextStyle {
    val face = Typeface.create("variable-$name", Typeface.NORMAL)
    return if (face == Typeface.DEFAULT) copy(fontWeight = weight)
    else copy(fontFamily = FontFamily(face), fontWeight = FontWeight.Normal)
}

internal val AppType: Typography by lazy {
    val t = Typography()
    Typography(
        displaySmall = t.displaySmall.copy(fontSize = 36.sp, lineHeight = 44.sp).system("display-small-emphasized", FontWeight.SemiBold),
        headlineMedium = t.headlineMedium.system("headline-medium-emphasized", FontWeight.SemiBold),
        headlineSmall = t.headlineSmall.system("headline-small-emphasized", FontWeight.SemiBold),
        titleLarge = t.titleLarge.system("title-large-emphasized", FontWeight.SemiBold),
        titleMedium = t.titleMedium.system("title-medium-emphasized", FontWeight.SemiBold),
        titleSmall = t.titleSmall.system("title-small-emphasized", FontWeight.SemiBold),
        bodyLarge = t.bodyLarge.system("body-large", FontWeight.Normal),
        bodyMedium = t.bodyMedium.system("body-medium", FontWeight.Normal),
        bodySmall = t.bodySmall.system("body-small", FontWeight.Normal),
        labelLarge = t.labelLarge.system("label-large-emphasized", FontWeight.SemiBold),
    )
}

@Composable internal fun Glyph(id: Int, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current, label: String? = null) =
    Icon(painterResource(id), label, modifier, tint)

/** Draws a Material shape that morphs whenever [target] changes. All animated reads happen while drawing. */
@Composable private fun Modifier.morphing(target: RoundedPolygon, color: Color, angle: () -> Float): Modifier {
    val progress = remember { Animatable(1f) }
    var pair by remember { mutableStateOf(target to target) }
    val morph = remember(pair) { Morph(pair.first, pair.second) }
    val path = remember { Path() }
    val fill by animateColorAsState(color, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "blob")
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(target) {
        if (pair.second !== target) {
            progress.snapTo(0f)
            pair = pair.second to target
            progress.animateTo(1f, spec)
        }
    }
    return drawBehind {
        morph.toPath(progress.value, path)
        rotate(angle()) { scale(size.width, size.height, pivot = androidx.compose.ui.geometry.Offset.Zero) { drawPath(path, fill) } }
    }
}

private val busyShapes = listOf(MaterialShapes.Cookie9Sided, MaterialShapes.Pill, MaterialShapes.Sunny, MaterialShapes.Clover4Leaf)

/** Status mark: a cookie with an icon, or a continuously morphing shape while work is running. */
@Composable internal fun StatusBlob(busy: Boolean, icon: Int, container: Color, content: Color, modifier: Modifier = Modifier) {
    val turn = remember { Animatable(0f) }
    var step by remember { mutableIntStateOf(0) }
    LaunchedEffect(busy) {
        if (busy) {
            launch { while (true) turn.animateTo(turn.value + 360f, tween(4200, easing = LinearEasing)) }
            while (true) { step = (step + 1) % busyShapes.size; delay(650) }
        } else {
            step = 0
            turn.animateTo(((turn.value + 60) / 40).roundToInt() * 40f, spring(.8f, 200f))
            turn.snapTo(0f)
        }
    }
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val shown by animateFloatAsState(if (busy) 0f else 1f, spec, label = "icon")
    Box(modifier.size(56.dp).morphing(busyShapes[step], container) { turn.value }, Alignment.Center) {
        Glyph(icon, Modifier.size(28.dp).graphicsLayer { alpha = shown.coerceIn(0f, 1f); scaleX = .3f + .7f * shown; scaleY = scaleX; rotationZ = -90 * (1 - shown) }, content)
    }
}

/** Leading mark of a SIM row: a circle with a short label that turns into a checked cookie. */
@Composable internal fun PickBlob(text: String, checked: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val on by animateFloatAsState(if (checked) 1f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "pick")
    Box(modifier.size(48.dp).morphing(if (checked) MaterialShapes.Cookie9Sided else MaterialShapes.Circle,
        if (checked) colors.primary else colors.secondaryContainer) { on * 40 }, Alignment.Center) {
        Text(text, Modifier.graphicsLayer { alpha = (1 - on).coerceIn(0f, 1f); scaleX = 1 - .7f * on; scaleY = scaleX },
            color = colors.onSecondaryContainer, style = MaterialTheme.typography.titleMedium)
        Glyph(R.drawable.ic_check, Modifier.graphicsLayer { alpha = on.coerceIn(0f, 1f); scaleX = .3f + .7f * on; scaleY = scaleX; rotationZ = -60 * (1 - on) }, colors.onPrimary)
    }
}

/** One row of a segmented list. Corners spring between resting, pressed and selected. */
@Composable internal fun Segment(first: Boolean, last: Boolean, modifier: Modifier = Modifier, selected: Boolean = false, enabled: Boolean = true,
    padding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 12.dp), role: Role? = null, click: (() -> Unit)? = null,
    source: MutableInteractionSource = remember { MutableInteractionSource() }, content: @Composable RowScope.() -> Unit) {
    val pressed by source.collectIsPressedAsState()
    val colors = MaterialTheme.colorScheme
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    fun corner(edge: Boolean) = when { selected -> 28f; pressed -> 20f; edge -> 28f; else -> 4f }
    val top = animateFloatAsState(corner(first), spec, label = "top")
    val bottom = animateFloatAsState(corner(last), spec, label = "bottom")
    val fill = animateColorAsState(if (selected) colors.primaryContainer else colors.surfaceBright, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "row")
    CompositionLocalProvider(LocalContentColor provides (if (selected) colors.onPrimaryContainer else colors.onSurface)) {
        Row(modifier.fillMaxWidth().graphicsLayer {
            val t = top.value.coerceAtLeast(0f).dp; val b = bottom.value.coerceAtLeast(0f).dp
            shape = RoundedCornerShape(t, t, b, b); clip = true
        }.drawBehind { drawRect(fill.value) }
            .then(if (click == null) Modifier else Modifier.clickable(source, ripple(), enabled, role = role, onClick = click))
            .heightIn(min = 56.dp).padding(padding).graphicsLayer { alpha = if (enabled) 1f else .38f },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}

@Composable internal fun Line(label: String, value: String, first: Boolean = false, last: Boolean = false) = Segment(first, last) {
    Text(label, style = MaterialTheme.typography.bodyLarge)
    Text(value, Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End,
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable internal fun Section(title: String, modifier: Modifier = Modifier) = Text(title,
    modifier.padding(start = 12.dp, top = 24.dp, bottom = 10.dp).semantics { heading() },
    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)

/** Text that rolls to its new value. */
@Composable internal fun Rolling(text: String, style: TextStyle, color: Color = LocalContentColor.current, maxLines: Int = Int.MAX_VALUE) {
    val move = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
    val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    AnimatedContent(text, transitionSpec = { (slideInVertically(move) { it / 2 } + fadeIn(fade)) togetherWith (slideOutVertically(move) { -it / 2 } + fadeOut(fade)) }, label = "text") {
        Text(it, style = style, color = color, maxLines = maxLines)
    }
}

/** Connected button group: the choice becomes a pill, and a pressed button pushes its neighbours aside. */
@Composable internal fun <T> Connected(options: List<Pair<T, String>>, value: T?, pick: (T) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, (key, title) ->
            val source = remember { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            val weight by animateFloatAsState(if (pressed) 1.2f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "squeeze")
            ToggleButton(value == key, { pick(key) }, Modifier.weight(weight.coerceAtLeast(.5f)).heightIn(min = 48.dp).semantics { role = Role.RadioButton },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }, colors = ToggleButtonDefaults.toggleButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                contentPadding = PaddingValues(horizontal = 4.dp), interactionSource = source) {
                Text(title, style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp), maxLines = 1)
            }
        }
    }
}

@Composable internal fun BigButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, tonal: Boolean = false, danger: Boolean = false, height: Int = 56, click: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Button(click, shapes = ButtonDefaults.shapes(RoundedCornerShape(50), RoundedCornerShape(14.dp)), modifier = modifier.height(height.dp), enabled = enabled,
        contentPadding = PaddingValues(horizontal = 12.dp),
        colors = when {
            danger -> ButtonDefaults.buttonColors(c.errorContainer, c.onErrorContainer)
            tonal -> ButtonDefaults.buttonColors(c.secondaryContainer, c.onSecondaryContainer)
            else -> ButtonDefaults.buttonColors()
        }) { Rolling(text, MaterialTheme.typography.titleMedium, maxLines = 1) }
}

@Composable internal fun RoundButton(icon: Int, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, size: Int = 48, click: () -> Unit) {
    val c = MaterialTheme.colorScheme
    FilledIconButton(click, shapes = IconButtonDefaults.shapes(RoundedCornerShape(50), RoundedCornerShape(14.dp)), modifier = modifier.size(size.dp), enabled = enabled,
        colors = IconButtonDefaults.filledIconButtonColors(if (size > 48) c.secondaryContainer else c.surfaceBright, if (size > 48) c.onSecondaryContainer else c.onSurfaceVariant)) {
        val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        AnimatedContent(icon, transitionSpec = { (androidx.compose.animation.scaleIn(spec, .3f) + fadeIn()) togetherWith (androidx.compose.animation.scaleOut(spec, .3f) + fadeOut()) }, label = label) {
            Glyph(it, label = label)
        }
    }
}

/** Alert with a springy entrance. */
@Composable internal fun Ask(icon: Int, title: String, text: String, yes: String, no: String? = "取消", danger: Boolean = false, dismiss: () -> Unit, confirm: () -> Unit) =
    BasicAlertDialog(dismiss) {
        val c = MaterialTheme.colorScheme
        val grow = remember { Animatable(0f) }
        val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        LaunchedEffect(Unit) { grow.animateTo(1f, spec) }
        Surface(Modifier.graphicsLayer { scaleX = .8f + .2f * grow.value; scaleY = scaleX; alpha = (grow.value * 1.6f).coerceIn(0f, 1f) },
            shape = RoundedCornerShape(32.dp), color = c.surfaceBright) {
            Column(Modifier.padding(24.dp)) {
                Box(Modifier.size(56.dp).graphicsLayer { rotationZ = -120 * (1 - grow.value) }) {
                    StatusBlob(false, icon, if (danger) c.errorContainer else c.primary, if (danger) c.onErrorContainer else c.onPrimary)
                }
                Text(title, Modifier.padding(top = 16.dp, bottom = 12.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                Text(text, Modifier.weight(1f, false).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (no != null) BigButton(no, Modifier.weight(1f), tonal = true, height = 48, click = dismiss)
                    BigButton(yes, Modifier.weight(1f), danger = danger, height = 48, click = confirm)
                }
            }
        }
    }

/** Staggered entrance, only for items composed right after the screen appears. */
@Composable internal fun Modifier.rise(index: Int, born: Long): Modifier {
    val shift = remember { Animatable(if (SystemClock.uptimeMillis() - born < 400) 1f else 0f) }
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(Unit) { if (shift.value > 0) { delay(index * 28L); shift.animateTo(0f, spec) } }
    return graphicsLayer { translationY = 32.dp.toPx() * shift.value; alpha = (1 - shift.value).coerceIn(0f, 1f) }
}

/** Small status bar in the current Pixel style: network type, four bars, battery pill. */
@Composable internal fun StatusBarPreview(network: String) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.clip(RoundedCornerShape(50)).background(c.surfaceContainerHighest).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Rolling(network, MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, lineHeight = 16.sp), c.onSurface)
        val ink = c.onSurface
        Spacer(Modifier.size(15.dp, 13.dp).drawBehind {
            val w = size.width / 4.9f
            repeat(4) { i ->
                val h = size.height * (.34f + .22f * i)
                drawRoundRect(ink, androidx.compose.ui.geometry.Offset(i * w * 1.3f, size.height - h), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(w / 2))
            }
        })
        Box(Modifier.size(24.dp, 13.dp).clip(RoundedCornerShape(5.dp)).drawBehind {
            drawRect(c.outline); drawRect(ink, size = size.copy(width = size.width * .8f))
        }, Alignment.Center) {
            Text("80", color = c.surface, style = MaterialTheme.typography.labelLarge.copy(fontSize = 10.sp, lineHeight = 12.sp))
        }
    }
}
