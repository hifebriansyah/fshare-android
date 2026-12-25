package id.situs.fshare.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import id.situs.fshare.Kind
import id.situs.fshare.R

// The colours of the web page (../fshare-web/index.html), which has one theme only: light.
val Blue = Color(0xFF2364E8)
val Ink = Color(0xFF172942)
val Muted = Color(0xFF61728A)
val Sky = Color(0xFFE6F0FC)
val Own = Color(0xFFD0E5FF)
val Field = Color(0xFFF3F6FA)
val Red = Color(0xFFC92D44)

fun type(size: TextUnit = 16.sp, color: Color = Ink, weight: FontWeight = FontWeight.Normal, line: Float = 1.4f) = TextStyle(
    color = color, fontSize = size, fontWeight = weight, lineHeight = size * line, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

@Composable
fun Label(text: String, modifier: Modifier = Modifier, style: TextStyle = type(), maxLines: Int = Int.MAX_VALUE) =
    BasicText(text, modifier, style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
fun Icon(@DrawableRes icon: Int, tint: Color, size: Dp = 21.dp) = Image(painterResource(icon), null, Modifier.size(size), colorFilter = ColorFilter.tint(tint))

@Composable
fun IconButton(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, tint: Color = Muted, back: Color = Color.Transparent, icons: Dp = 21.dp, onClick: () -> Unit) = Box(
    modifier.size(44.dp).padding(2.dp).clip(CircleShape).background(back).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
    contentAlignment = Alignment.Center,
) { Icon(icon, tint, icons) }

@Composable
fun Button(text: String, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, back: Color = Blue, ink: Color = Color.White, onClick: () -> Unit) = Row(
    modifier.heightIn(min = 44.dp).clip(CircleShape).background(back).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (icon != null) Icon(icon, ink, 18.dp)
    Label(text, style = type(14.sp, ink, FontWeight.SemiBold), maxLines = 1)
}

@Composable
fun Ask(title: String, onClose: () -> Unit, action: String, danger: Boolean = false, onAction: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Dialog(onClose) {
    Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Label(title, style = type(18.sp, weight = FontWeight.Bold))
        content()
        Row(Modifier.align(Alignment.End).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button("Cancel", back = Color(0xFFEEF3FA), ink = Ink, onClick = onClose)
            Button(action, back = if (danger) Red else Blue, onClick = onAction)
        }
    }
}

class Choice(@param:DrawableRes val icon: Int, val name: String, val danger: Boolean = false, val onClick: () -> Unit)

/** A list to pick one from. */
@Composable
fun Choose(title: String, onClose: () -> Unit, choices: List<Choice>) = Dialog(onClose) {
    Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Label(title, style = type(17.sp, weight = FontWeight.Bold), maxLines = 3)
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(choices) { choice ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { onClose(); choice.onClick() }.heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 10.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    Icon(choice.icon, if (choice.danger) Red else Blue)
                    Label(choice.name, style = type(color = if (choice.danger) Red else Ink))
                }
            }
        }
        Button("Cancel", Modifier.align(Alignment.End), back = Color(0xFFEEF3FA), ink = Ink, onClick = onClose)
    }
}

/** The square with the icon of a file's kind. */
@Composable
fun Tile(kind: Kind, own: Boolean) {
    val (icon, ink, back) = when (kind) {
        Kind.VIDEO -> Triple(R.drawable.ic_video, Color(0xFF7943C9), Color(0xFFF0E6FF))
        Kind.PDF -> Triple(R.drawable.ic_file_text, Color(0xFFD64452), Color(0xFFFFEAEB))
        Kind.AUDIO -> Triple(R.drawable.ic_music, Color(0xFFBA560C), Color(0xFFFFEDD5))
        Kind.IMAGE -> Triple(R.drawable.ic_image, Color(0xFF087963), Color(0xFFDAF6EE))
        else -> Triple(R.drawable.ic_file_text, Blue, if (own) Color(0xBEFFFFFF) else Color(0xFFE9F2FF))
    }
    Box(Modifier.size(38.dp).background(back, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { Icon(icon, ink, 22.dp) }
}
