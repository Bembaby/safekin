package dev.safekin.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Synthetic builds get the highlighter. A dark page keeps the strip neutral. */
@Composable
fun stripColor(synthetic: Boolean): Color {
    val palette = LocalPalette.current
    return if (synthetic && palette === LightPalette) palette.mark else palette.tray
}

/** The app name and what kind of records it holds. */
@Composable
fun NameStrip(name: String, records: String, synthetic: Boolean, modifier: Modifier = Modifier) {
    // Ink reads on both strip colors in either theme.
    val ink = LocalPalette.current.ink
    FlowRow(
        modifier
            .fillMaxWidth()
            .background(stripColor(synthetic))
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier.padding(end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(painterResource(R.drawable.safekin_mark), null, Modifier.size(26.dp))
            Text(name, color = ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        }
        Text(records, color = ink, fontSize = 15.sp)
    }
}

/** A tray for a decision or a form. The highlighted tray asks to be read before continuing. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalPalette.current
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = if (highlight) palette.band else palette.tray,
        contentColor = palette.ink
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

/** Records and settings sit on the page itself, under a rule. */
@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        HorizontalDivider(thickness = 2.dp, color = LocalPalette.current.ink)
        Title(title)
        content()
    }
}

@Composable
fun Title(text: String, big: Boolean = false) {
    Text(
        text,
        fontWeight = FontWeight.Bold,
        fontSize = if (big) 32.sp else 21.sp,
        lineHeight = if (big) 38.sp else 27.sp,
        letterSpacing = if (big) (-0.015).em else 0.em,
        modifier = Modifier.semantics { heading() }
    )
}

@Composable
fun Info(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, fontSize = 17.sp, lineHeight = 25.sp)

/** Dates, sources and limits. Quieter than a value and still easy to read. */
@Composable
fun Detail(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier,
    color = LocalPalette.current.soft,
    fontSize = 16.sp,
    lineHeight = 23.sp
)

/** A pairing code or file row. */
@Composable
fun Code(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier,
    style = LocalTextStyle.current.copy(fontFamily = SafeKinMono),
    fontSize = 18.sp,
    lineHeight = 27.sp
)

private val inset = PaddingValues(horizontal = 18.dp, vertical = 10.dp)

@Composable
fun Action(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick,
        Modifier.fillMaxWidth().heightIn(min = 56.dp),
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        contentPadding = inset
    ) {
        ControlLabel(label, Modifier.fillMaxWidth())
    }
}

@Composable
fun Secondary(label: String, enabled: Boolean = true, onClick: () -> Unit) = Outlined(
    label,
    enabled,
    Modifier.fillMaxWidth().heightIn(min = 52.dp),
    Modifier.fillMaxWidth(),
    onClick
)

/** Sits beside others of its kind, as wide as its label. */
@Composable
fun Minor(label: String, onClick: () -> Unit) =
    Outlined(label, true, Modifier.heightIn(min = 48.dp), Modifier, onClick)

@Composable
private fun Outlined(
    label: String,
    enabled: Boolean,
    modifier: Modifier,
    labelModifier: Modifier,
    onClick: () -> Unit
) {
    val palette = LocalPalette.current
    OutlinedButton(
        onClick,
        modifier,
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        colors =
            ButtonDefaults.outlinedButtonColors(
                containerColor = palette.page,
                contentColor = palette.ink,
                disabledContainerColor = palette.page
            ),
        border = BorderStroke(2.dp, if (enabled) palette.edge else palette.rule),
        contentPadding = inset
    ) {
        ControlLabel(label, labelModifier)
    }
}

@Composable
private fun ControlLabel(text: String, modifier: Modifier) = Text(
    text,
    modifier,
    fontWeight = FontWeight.Bold,
    fontSize = 17.sp,
    lineHeight = 23.sp,
    textAlign = TextAlign.Center
)

@Composable
fun OptionSwitch(
    text: String,
    selected: Boolean,
    enabled: Boolean = true,
    toggle: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 52.dp)
            .toggleable(
                value = selected,
                role = Role.Checkbox,
                enabled = enabled,
                onValueChange = toggle
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Checkbox(
            checked = selected,
            enabled = enabled,
            onCheckedChange = null,
            colors = CheckboxDefaults.colors(uncheckedColor = LocalPalette.current.edge)
        )
        Info(text)
    }
}
