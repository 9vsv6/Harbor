package app.harbor.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.LibraryGroupSection
import app.harbor.android.data.Repository
import app.harbor.android.i18n.Text

/** views/library/groups/group-sections.tsx. Removing a section keeps its groups and lists. */
@Composable
internal fun LibraryGroupSections(repository: Repository) {
    val settings by repository.settings.collectAsState()
    var open by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).background(HarborColors.Elevated)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { open = !open }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Home sections", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            val rotation by androidx.compose.animation.core.animateFloatAsState(if (open) 180f else 0f, androidx.compose.animation.core.tween(150), label = "home sections")
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkMuted, modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = rotation })
        }
        if (open) Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Create sections here, then choose a Home section when editing a group. Use Customize Home to arrange the rows.", color = HarborColors.InkMuted, fontSize = 14.sp)
            settings.libraryGroupSections.forEach { section ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(section.name, color = HarborColors.Ink, fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GroupButton("Rename") { editing = section.id; name = section.name }
                        GroupButton("Remove section") {
                            repository.updateSettings { current -> current.copy(
                                libraryGroupSections = current.libraryGroupSections.filterNot { it.id == section.id },
                                libraryGroups = current.libraryGroups.map { if (it.homeSectionId == section.id) it.copy(homeSectionId = null) else it },
                            ) }
                            if (editing == section.id) editing = null
                        }
                    }
                }
            }
            Text("Removing a section moves its groups back to My Groups. Your groups and lists are kept.", color = HarborColors.InkSubtle, fontSize = 12.sp)
            if (editing != null) {
                Text("Section name", color = HarborColors.InkMuted, fontSize = 13.sp)
                LibrarySearch(name, { name = it.take(100) }, placeholder = "Section name")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GroupButton("Save", enabled = name.isNotBlank()) {
                        repository.updateSettings { current -> current.copy(libraryGroupSections =
                            if (editing == "") current.libraryGroupSections + LibraryGroupSection(java.util.UUID.randomUUID().toString(), name.trim())
                            else current.libraryGroupSections.map { if (it.id == editing) it.copy(name = name.trim()) else it }) }
                        editing = null
                    }
                    GroupButton("Cancel") { editing = null }
                }
            } else GroupButton("New Home section") { editing = ""; name = "" }
        }
    }
}
