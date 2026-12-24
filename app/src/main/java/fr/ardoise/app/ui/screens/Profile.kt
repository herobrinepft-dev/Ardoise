package fr.ardoise.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.AvatarKind
import fr.ardoise.app.data.AvatarStyle
import fr.ardoise.app.data.Student
import fr.ardoise.app.ui.AppViewModel

val AvatarIcons: List<ImageVector> = listOf(
    Icons.Rounded.Face, Icons.Rounded.School, Icons.Rounded.Pets, Icons.Rounded.SportsSoccer,
    Icons.Rounded.MusicNote, Icons.Rounded.Palette, Icons.Rounded.RocketLaunch, Icons.Rounded.AutoAwesome,
    Icons.Rounded.Science, Icons.Rounded.Bolt, Icons.Rounded.Favorite, Icons.Rounded.Star,
    Icons.Rounded.EmojiEmotions, Icons.Rounded.SportsEsports, Icons.Rounded.LocalFlorist, Icons.Rounded.Psychology,
)

val AvatarColors: List<Color> = listOf(
    0xFF6366F1, 0xFF0EA5E9, 0xFF10B981, 0xFFF59E0B, 0xFFEF4444, 0xFFEC4899, 0xFF8B5CF6, 0xFF14B8A6, 0xFF64748B,
).map { Color(it) }

/** Student avatar honouring the user's customisation. */
@Composable
fun ProfileAvatar(vm: AppViewModel, student: Student?, size: Dp) {
    val styles by vm.avatarStyles.collectAsStateWithLifecycle()
    val custom by vm.customPhotos.collectAsStateWithLifecycle()
    val photos by vm.photos.collectAsStateWithLifecycle()
    if (student == null) {
        fr.ardoise.app.ui.components.Avatar("", null, size); return
    }
    val style = styles[student.id] ?: AvatarStyle()
    LaunchedEffect(student.photo, style.kind) {
        if (style.kind == AvatarKind.SCHOOL_PHOTO) vm.loadPhoto(student.photo)
    }
    AvatarFor(style, student.initials, schoolPhoto = photos[student.photo], customPhoto = custom[student.id], size = size)
}

@Composable
private fun AvatarFor(
    style: AvatarStyle,
    initials: String,
    schoolPhoto: android.graphics.Bitmap?,
    customPhoto: android.graphics.Bitmap?,
    size: Dp,
) {
    val color = AvatarColors[style.color.coerceIn(0, AvatarColors.lastIndex)]
    when {
        style.kind == AvatarKind.CUSTOM_PHOTO && customPhoto != null -> PhotoCircle(customPhoto, size)
        style.kind == AvatarKind.SCHOOL_PHOTO && schoolPhoto != null -> PhotoCircle(schoolPhoto, size)
        style.kind == AvatarKind.ICON -> Box(
            Modifier.size(size).clip(CircleShape).background(color), contentAlignment = Alignment.Center,
        ) {
            Icon(AvatarIcons[style.icon.coerceIn(0, AvatarIcons.lastIndex)], null, tint = Color.White, modifier = Modifier.size(size * 0.55f))
        }
        style.kind == AvatarKind.INITIALS -> Box(
            Modifier.size(size).clip(CircleShape).background(color), contentAlignment = Alignment.Center,
        ) {
            Text(initials.ifBlank { "?" }, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.38f).sp)
        }
        else -> fr.ardoise.app.ui.components.Avatar(initials, null, size)
    }
}

@Composable
private fun PhotoCircle(bmp: android.graphics.Bitmap, size: Dp) {
    Image(
        bmp.asImageBitmap(), null, contentScale = ContentScale.Crop,
        modifier = Modifier.size(size).clip(CircleShape),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileCustomizeSheet(vm: AppViewModel, student: Student, onDismiss: () -> Unit) {
    val styles by vm.avatarStyles.collectAsStateWithLifecycle()
    val custom by vm.customPhotos.collectAsStateWithLifecycle()
    val photos by vm.photos.collectAsStateWithLifecycle()
    val style = styles[student.id] ?: AvatarStyle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.setCustomPhoto(student, uri)
    }
    LaunchedEffect(Unit) { vm.loadPhoto(student.photo) }
    fun set(s: AvatarStyle) = vm.setAvatarStyle(student, s)

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                AvatarFor(style, student.initials, photos[student.photo], custom[student.id], 112.dp)
                Spacer(Modifier.height(10.dp))
                Text(student.fullName, style = MaterialTheme.typography.titleLarge)
                Text(
                    "Visible uniquement dans l'application, sur cet appareil.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text("Photo de profil", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 22.dp, bottom = 10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OptionTile(
                    Modifier.weight(1f), Icons.Rounded.PhotoLibrary, "Ma photo",
                    selected = style.kind == AvatarKind.CUSTOM_PHOTO && custom[student.id] != null,
                ) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                OptionTile(
                    Modifier.weight(1f), Icons.Rounded.AccountBox, "Établissement",
                    selected = style.kind == AvatarKind.SCHOOL_PHOTO,
                ) { set(style.copy(kind = AvatarKind.SCHOOL_PHOTO)) }
                OptionTile(
                    Modifier.weight(1f), Icons.Rounded.TextFields, "Initiales",
                    selected = style.kind == AvatarKind.INITIALS,
                ) { set(style.copy(kind = AvatarKind.INITIALS)) }
            }

            val ctx = androidx.compose.ui.platform.LocalContext.current
            var pawTaps by remember { mutableIntStateOf(0) }
            var pawLast by remember { mutableLongStateOf(0L) }
            Text("Icône du compte", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 22.dp, bottom = 10.dp))
            AvatarIcons.chunked(8).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    row.forEachIndexed { j, icon ->
                        val index = AvatarIcons.indexOf(icon)
                        val selected = style.kind == AvatarKind.ICON && style.icon == index
                        Box(
                            Modifier.size(38.dp).clip(CircleShape)
                                .background(if (selected) AvatarColors[style.color.coerceIn(0, AvatarColors.lastIndex)] else MaterialTheme.colorScheme.surfaceContainerHighest)
                                .clickable {
                                    set(style.copy(kind = AvatarKind.ICON, icon = index))
                                    // Easter egg: tickle the paw 5 times in a row and the cat shows up.
                                    if (icon == Icons.Rounded.Pets) {
                                        val now = System.currentTimeMillis()
                                        pawTaps = if (now - pawLast < 800) pawTaps + 1 else 1
                                        pawLast = now
                                        if (pawTaps >= 5) { pawTaps = 0; onDismiss(); fr.ardoise.app.data.EasterEggs.showCat(ctx) }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(icon, null, Modifier.size(20.dp), tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            Text("Couleur", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 18.dp, bottom = 10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                AvatarColors.forEachIndexed { i, c ->
                    val selected = style.color == i
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).background(c)
                            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                            .clickable {
                                set(style.copy(color = i, kind = if (style.kind == AvatarKind.ICON || style.kind == AvatarKind.INITIALS) style.kind else AvatarKind.ICON))
                            },
                    )
                }
            }
            Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth().padding(top = 24.dp), shape = RoundedCornerShape(16.dp)) {
                Text("Terminé")
            }
        }
    }
}

@Composable
private fun OptionTile(modifier: Modifier, icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick, modifier = modifier, shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = if (selected) androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(Modifier.padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}
