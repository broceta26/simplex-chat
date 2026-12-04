package chat.simplex.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowState
import chat.simplex.common.model.*
import chat.simplex.common.model.ChatController.appPrefs
import chat.simplex.common.simplexWindowState
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.chat.*
import chat.simplex.common.views.chat.group.PreviewGroupChatInfoLayout
import chat.simplex.common.views.chatlist.SapatHomeView
import chat.simplex.common.views.helpers.*
import chat.simplex.common.views.usersettings.SapatThemeView
import chat.simplex.common.views.usersettings.PreviewSettingsLayout
import chat.simplex.common.views.localauth.PasscodeView
import chat.simplex.res.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.datetime.Instant
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface
import java.io.File
import java.util.Locale
import java.util.TimeZone
import kotlin.test.Test

// Renders the Shapat screens in Terminal (K) and Classic (A), each in system light and dark mode, for review. Runs only when SAPAT_SHOTS is set.
class SapatShotsTest {
  private val w = 390
  private val h = 844

  private fun contact(id: Long, name: String) =
    ChatInfo.Direct(Contact.sampleData.copy(contactId = id, localDisplayName = name, profile = LocalProfile.sampleData.copy(displayName = name, fullName = "")))

  private fun item(id: Long, text: String, sent: Boolean, ts: String, member: GroupMember? = null) =
    ChatItem.getSampleData(id = id, dir = if (sent) CIDirection.DirectSnd() else if (member != null) CIDirection.GroupRcv(member) else CIDirection.DirectRcv(), ts = Instant.parse(ts), text = text)

  private fun sampleChats(): List<Chat> {
    val group = ChatInfo.Group(GroupInfo.sampleData.copy(groupId = 9, localDisplayName = "Office", groupProfile = GroupProfile.sampleData.copy(displayName = "Office", fullName = "")), groupChatScope = null)
    val bora = GroupMember.sampleData.copy(localDisplayName = "Brian", memberProfile = GroupMember.sampleData.memberProfile.copy(displayName = "Brian"))
    return listOf(
      Chat(null, contact(2, "Mark"), listOf(item(1, "See you tomorrow at 10", false, "2026-11-22T03:52:00Z")), Chat.ChatStats(unreadCount = 2)),
      Chat(null, contact(3, "Anna"), listOf(item(2, "I sent you the file", true, "2026-11-21T18:10:00Z"))),
      Chat(null, group, listOf(item(3, "Sure", false, "2026-11-21T12:00:00Z", bora)), Chat.ChatStats(unreadCount = 8)),
      Chat(null, contact(4, "Stefan Nikolic"), listOf(item(4, "I'll text you when I get there", false, "2026-11-20T09:00:00Z"))),
      Chat(null, contact(5, "titan"), listOf(item(5, "All works, thanks!", true, "2026-11-19T20:00:00Z"))),
    )
  }

  private fun shot(file: File, content: @Composable () -> Unit) {
    var height = 0
    val frame = renderScene(width = w, height = h, frames = 4) {
      AppBarHandler.appBarMaxHeightPx = with(LocalDensity.current) { AppBarHeight.roundToPx() }
      Box(Modifier.size(w.dp, h.dp).background(CurrentColors.collectAsState().value.colors.background).onSizeChanged { height = it.height }) {
        CompositionLocalProvider(LocalAppBarHandler provides rememberAppBarHandler()) { SimpleXTheme { content() } }
      }
    }
    val img = Surface.makeRasterN32Premul(w, h).run { canvas.drawImage(frame, 0f, 0f); makeImageSnapshot() }
    file.writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
  }

  @Test
  fun renderSapatScreens() {
    val dir = System.getenv("SAPAT_SHOTS")?.let { File(it).apply { mkdirs() } } ?: return
    val theme = appPrefs.currentTheme.get()!!
    val style = appPrefs.sapatStyle.get()
    val overrides = appPrefs.themeOverrides.get()
    Locale.setDefault(Locale.forLanguageTag("en-GB"))
    TimeZone.setDefault(TimeZone.getTimeZone("Europe/Belgrade"))
    simplexWindowState.windowState = WindowState(size = DpSize(w.dp, h.dp))
    appPrefs.densityScale.set(1f)
    appPrefs.themeOverrides.set(listOf())
    val chats = sampleChats()
    try {
      for ((st, base) in listOf("K" to DefaultTheme.LIGHT, "K" to DefaultTheme.DARK, "A" to DefaultTheme.LIGHT, "A" to DefaultTheme.DARK)) {
        appPrefs.sapatStyle.set(st)
        ThemeManager.applyTheme(base.themeName)
        val tag = "$st-${base.name.lowercase()}"
        ChatModel.chatRunning.value = true
        ChatModel.chatsContext.chats.value = androidx.compose.runtime.snapshots.SnapshotStateList<Chat>().apply { addAll(chats) }
        shot(File(dir, "$tag-1-pocetna.png")) { SapatHomeView(ChatModel, MutableStateFlow(AnimatedViewState.GONE), stopped = false) }
        shot(File(dir, "$tag-2-razgovor.png")) {
          PreviewGroupChatLayoutTerminal()
        }
        // Terminal with the bubble layout, for people who switch the chat layout to bubbles
        if (st == "K") shot(File(dir, "$tag-2b-razgovor-oblacici.png")) { PreviewChatLayout() }
        shot(File(dir, "$tag-3-grupa.png")) { PreviewGroupChatInfoLayout() }
        shot(File(dir, "$tag-4-tema.png")) { SapatThemeView() }
        shot(File(dir, "$tag-5-podesavanja.png")) { PreviewSettingsLayout() }
        shot(File(dir, "$tag-6-pin.png")) {
          PasscodeView(remember { mutableStateOf("1379") }, generalGetString(MR.strings.la_enter_app_passcode), generalGetString(MR.strings.auth_unlock), generalGetString(MR.strings.submit_passcode), submit = {}, cancel = {})
        }
      }
    } finally {
      appPrefs.sapatStyle.set(style)
      appPrefs.themeOverrides.set(overrides)
      ThemeManager.applyTheme(theme)
    }
  }
}
