package fr.ardoise.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.foundation.clickable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.Account
import fr.ardoise.app.ui.components.Avatar
import fr.ardoise.app.ui.screens.*

enum class Tab(val label: String, val icon: ImageVector, val iconSelected: ImageVector) {
    HOME("Accueil", Icons.Outlined.Home, Icons.Rounded.Home),
    GRADES("Notes", Icons.Outlined.Insights, Icons.Rounded.Insights),
    AGENDA("Agenda", Icons.Outlined.CalendarMonth, Icons.Rounded.CalendarMonth),
    HOMEWORK("Devoirs", Icons.Outlined.TaskAlt, Icons.Rounded.TaskAlt),
    AI("IA", Icons.Outlined.AutoAwesome, Icons.Rounded.AutoAwesome),
}

@Composable
fun ArdoiseApp(vm: AppViewModel) {
    val session by vm.session.collectAsStateWithLifecycle()
    val loginUi by vm.loginUi.collectAsStateWithLifecycle()

    when (val s = session) {
        Session.Starting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        Session.LoggedOut, is Session.Qcm -> LoginScreen(
            ui = loginUi,
            qcm = (s as? Session.Qcm)?.question,
            onLogin = vm::login,
            onDemo = vm::startDemo,
            onAnswer = vm::answerQcm,
            onCancelQcm = vm::cancelQcm,
            otherProfiles = vm.otherProfiles(),
            onSwitchProfile = vm::switchProfile,
            onPronote = vm::loginPronote,
            onPronoteQr = vm::loginPronoteQr,
            onClearError = vm::clearLoginError,
        )
        is Session.Ready -> {
            // Terms of use and privacy policy must be accepted (again, after a major update) first.
            val legal by vm.legalPending.collectAsStateWithLifecycle()
            val welcome by vm.showWelcome.collectAsStateWithLifecycle()
            when {
                legal.isNotEmpty() -> LegalConsentScreen(vm, legal)
                welcome -> WelcomeScreen(s.account.students.firstOrNull()?.firstName?.lowercase()?.replaceFirstChar { it.titlecase() }.orEmpty(), onDone = vm::finishWelcome)
                else -> MainShell(vm, s.account)
            }
        }
    }
}

@Composable
private fun MainShell(vm: AppViewModel, account: Account) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    val stack = remember { mutableStateListOf<String>() }
    var showSwitcher by remember { mutableStateOf(false) }
    val snackHost = remember { SnackbarHostState() }
    val snack by vm.snack.collectAsStateWithLifecycle()

    LaunchedEffect(snack) {
        snack?.let { snackHost.showSnackbar(it); vm.consumeSnack() }
    }

    // Easter eggs: announcements, confetti and the surprises tied to the date / time.
    val eggMessage by fr.ardoise.app.data.EasterEggs.message.collectAsStateWithLifecycle()
    val confetti by fr.ardoise.app.data.EasterEggs.confetti.collectAsStateWithLifecycle()
    LaunchedEffect(eggMessage) {
        eggMessage?.let { fr.ardoise.app.data.EasterEggs.message.value = null; snackHost.showSnackbar(it) }
    }
    val eggCtx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        val eggs = fr.ardoise.app.data.EasterEggs
        eggs.load(eggCtx)
        if (eggs.isNight()) eggs.find(eggCtx, fr.ardoise.app.data.EasterEggs.Egg.NIGHT)
        else if (eggs.season() != null) eggs.find(eggCtx, fr.ardoise.app.data.EasterEggs.Egg.SEASON)
    }

    BackHandler(enabled = stack.isNotEmpty() || tab != Tab.HOME) {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) else tab = Tab.HOME
    }

    val nav = remember {
        Nav(
            openTab = { stack.clear(); tab = it },
            push = { stack.add(it) },
            pop = { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) },
            switchStudent = { showSwitcher = true },
        )
    }

    // Deep links coming from notifications.
    val pendingRoute by vm.pendingRoute.collectAsStateWithLifecycle()
    LaunchedEffect(pendingRoute) {
        val r = pendingRoute ?: return@LaunchedEffect
        vm.pendingRoute.value = null
        stack.clear()
        if (r.startsWith("tab:")) {
            tab = runCatching { Tab.valueOf(r.removePrefix("tab:")) }.getOrDefault(Tab.HOME)
        } else {
            tab = Tab.HOME
            if (r.startsWith("msg:")) { vm.loadMessages(); stack.add("messages") }
            stack.add(r)
        }
    }

    // Friend code received through an ardoise://ami/ link: open the friends page, code pre-filled.
    val pendingFriend by vm.pendingFriendCode.collectAsStateWithLifecycle()
    LaunchedEffect(pendingFriend) {
        if (pendingFriend == null || stack.lastOrNull() == "friends") return@LaunchedEffect
        stack.clear(); tab = Tab.HOME; stack.add("more"); stack.add("friends")
    }

    // Ask for the notification permission once (Android 13+).
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val permLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) vm.testNotifications() }
    LaunchedEffect(Unit) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && settings.notifEnabled &&
            !fr.ardoise.app.data.Notifier.canPost(ctx) && !vm.askedNotificationPermission
        ) {
            vm.askedNotificationPermission = true
            permLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackHost) },
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            // Full-screen experiences (games, story, snow globe) hide the tab bar.
            val immersive = stack.lastOrNull()?.let { it.startsWith("game:") || it == "recap" || it == "wrapped" || it == "snowglobe" || it == "welcome" || it.startsWith("docview:") || it.startsWith("canteen:") } == true
            if (!immersive) {
            if (fr.ardoise.app.ui.theme.LocalGlass.current) {
                HorizontalDivider(color = androidx.compose.ui.graphics.Color.White.copy(alpha = if (fr.ardoise.app.ui.theme.LocalIsDark.current) 0.12f else 0.7f))
            }
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                Tab.entries.forEach { t ->
                    val selected = tab == t
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            if (selected) stack.clear() else { stack.clear(); tab = t }
                        },
                        icon = { Icon(if (selected) t.iconSelected else t.icon, contentDescription = t.label) },
                        label = { Text(t.label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
                    )
                }
            }
            }
        },
    ) { pad ->
        Box(Modifier.padding(bottom = pad.calculateBottomPadding()).fillMaxSize()) {
            val top = stack.lastOrNull()
            AnimatedContent(
                targetState = top ?: "tab:${tab.name}",
                transitionSpec = {
                    val forward = targetState.startsWith("tab:").not()
                    if (initialState.startsWith("tab:") && targetState.startsWith("tab:")) {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(120))
                    } else if (forward) {
                        (slideInHorizontally(tween(260)) { it / 3 } + fadeIn(tween(220))) togetherWith
                            (slideOutHorizontally(tween(260)) { -it / 6 } + fadeOut(tween(160)))
                    } else {
                        (slideInHorizontally(tween(260)) { -it / 6 } + fadeIn(tween(220))) togetherWith
                            (slideOutHorizontally(tween(260)) { it / 3 } + fadeOut(tween(160)))
                    }
                },
                label = "nav",
            ) { route ->
                when {
                    route == "tab:HOME" -> HomeScreen(vm, nav)
                    route == "tab:GRADES" -> GradesScreen(vm)
                    route == "tab:AGENDA" -> AgendaScreen(vm)
                    route == "tab:HOMEWORK" -> HomeworkScreen(vm)
                    route == "tab:AI" -> AssistantScreen(vm, nav)
                    route == "more" -> MoreScreen(vm, nav)
                    route == "vie" -> SchoolLifeScreen(vm, nav)
                    route == "messages" -> MessagesScreen(vm, nav)
                    route.startsWith("msg:") -> MessageDetailScreen(vm, nav, route.removePrefix("msg:").toInt())
                    route == "settings" -> SettingsScreen(vm, nav)
                    route == "personalize" -> PersonalizeScreen(vm, nav)
                    route == "accounts" -> AccountsScreen(vm, nav)
                    route == "updates" -> UpdatesScreen(vm, nav)
                    route == "friends" -> FriendsScreen(vm, nav)
                    route.startsWith("friend:") -> FriendDetailScreen(vm, nav, route.removePrefix("friend:"))
                    route == "parcoursup" -> ParcoursupScreen(vm, nav)
                    route == "eggs" -> fr.ardoise.app.ui.components.EasterEggsScreen(onBack = nav.pop)
                    route == "focus" -> FocusScreen(vm, nav)
                    route == "games" -> GamesScreen(nav)
                    route == "game:math" -> MathGameScreen(nav)
                    route == "game:flakes" -> FlakesGameScreen(nav)
                    route == "recap" -> RecapScreen(vm, nav)
                    route == "wrapped" -> WrappedScreen(vm, nav)
                    route == "documents" -> DocumentsScreen(vm, nav)
                    route == "canteen" -> CanteenScreen(vm, nav)
                    route == "turboself" -> TurboSelfScreen(vm, nav)
                    route.startsWith("canteen:") -> CanteenCardScreen(nav, route.removePrefix("canteen:"))
                    route.startsWith("docview:") -> DocumentViewerScreen(vm, nav, route.removePrefix("docview:"))
                    route == "welcome" -> WelcomeScreen(vm.student?.firstName?.lowercase()?.replaceFirstChar { it.titlecase() }.orEmpty(), onDone = nav.pop)
                    route == "snowglobe" -> fr.ardoise.app.ui.components.SnowGlobeScreen(onBack = nav.pop)
                    route == "advent" -> fr.ardoise.app.ui.components.AdventScreen(onBack = nav.pop)
                    route == "privacy" -> PrivacyScreen(vm, nav)
                    route.startsWith("legal:") -> LegalDocumentScreen(route.removePrefix("legal:"), onBack = nav.pop)
                    route.startsWith("psup:") -> FormationScreen(vm, nav, route.removePrefix("psup:"))
                    else -> HomeScreen(vm, nav)
                }
            }
        }
    }

    // Christmas Eve gift: appears on 24 December at 15:00, even while the app is open.
    val giftCtx = androidx.compose.ui.platform.LocalContext.current
    val giftReady by fr.ardoise.app.data.Gift.ready.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        while (true) { fr.ardoise.app.data.Gift.refresh(giftCtx); kotlinx.coroutines.delay(20_000) }
    }
    fr.ardoise.app.ui.components.GiftOverlay(
        visible = giftReady,
        onUsePalette = {
            vm.setFestiveColors(false)
            vm.applyPersonalization(fr.ardoise.app.data.Palettes.all.lastIndex, fr.ardoise.app.data.AppIcons.current(giftCtx))
        },
        onSnowGlobe = { nav.push("snowglobe") },
    )

    // Christmas midnight: plays at 00:00 sharp if the app is open, and invites to allow opening by itself.
    LaunchedEffect(Unit) {
        val wait = java.time.Duration.between(java.time.LocalDateTime.now(), fr.ardoise.app.data.ChristmasMidnight.nextMidnight()).toMillis()
        if (wait in 0..(26L * 3600_000)) {
            kotlinx.coroutines.delay(wait + 200)
            if (fr.ardoise.app.data.ChristmasMidnight.due(giftCtx)) fr.ardoise.app.data.ChristmasMidnight.launch(giftCtx)
        }
    }
    var noelInvite by remember { mutableStateOf(false) }
    LaunchedEffect(giftReady) {
        while (true) {
            noelInvite = !giftReady && fr.ardoise.app.data.ChristmasMidnight.shouldInvite(giftCtx)
            kotlinx.coroutines.delay(2_000)
        }
    }
    if (noelInvite) {
        AlertDialog(
            onDismissRequest = { fr.ardoise.app.data.ChristmasMidnight.dismissInvite(giftCtx); noelInvite = false },
            icon = { Text("🎅", fontSize = androidx.compose.ui.unit.TextUnit(34f, androidx.compose.ui.unit.TextUnitType.Sp)) },
            title = { Text("Rendez-vous à minuit !") },
            text = {
                Text(
                    "Le 25 décembre à minuit pile, Ardoise s'ouvrira toute seule pour te souhaiter un joyeux Noël, avec une surprise animée. 🎄\n\n" +
                        "Pour qu'elle puisse s'ouvrir même si tu es dans une autre appli ou que ton téléphone est verrouillé, autorise-la à " +
                        "s'afficher par-dessus les autres applis (et, sur Xiaomi, « Afficher les fenêtres pop-up en arrière-plan »).",
                )
            },
            confirmButton = { TextButton(onClick = { fr.ardoise.app.data.ChristmasMidnight.openSettings(giftCtx) }) { Text("Autoriser") } },
            dismissButton = {
                TextButton(onClick = { fr.ardoise.app.data.ChristmasMidnight.dismissInvite(giftCtx); noelInvite = false }) { Text("Plus tard") }
            },
        )
    }

    fr.ardoise.app.ui.components.ConfettiOverlay(confetti)
    val gifts by fr.ardoise.app.data.EasterEggs.gifts.collectAsStateWithLifecycle()
    val sleigh by fr.ardoise.app.data.EasterEggs.sleigh.collectAsStateWithLifecycle()
    fr.ardoise.app.ui.components.GiftRainOverlay(gifts)
    fr.ardoise.app.ui.components.SleighOverlay(sleigh)
    val cat by fr.ardoise.app.data.EasterEggs.cat.collectAsStateWithLifecycle()
    fr.ardoise.app.ui.components.CatOverlay(cat)

    if (showSwitcher) StudentSwitcher(vm, account) { showSwitcher = false }
}

class Nav(
    val openTab: (Tab) -> Unit,
    val push: (String) -> Unit,
    val pop: () -> Unit,
    val switchStudent: () -> Unit,
)

@Composable
private fun StudentSwitcher(vm: AppViewModel, account: Account, onDismiss: () -> Unit) {
    val current by vm.studentIndex.collectAsStateWithLifecycle()
    val photos by vm.photos.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { account.students.forEach { vm.loadPhoto(it.photo) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.SwitchAccount, null) },
        title = { Text("Choisir un enfant") },
        text = {
            LazyColumn {
                itemsIndexed(account.students) { i, st ->
                    ListItem(
                        headlineContent = { Text(st.fullName, fontWeight = FontWeight.SemiBold) },
                        supportingContent = { Text(st.className.ifBlank { st.school }) },
                        leadingContent = { ProfileAvatar(vm, st, 40.dp) },
                        trailingContent = { RadioButton(selected = i == current, onClick = null) },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        modifier = Modifier.padding(vertical = 2.dp).clickable { vm.selectStudent(i); onDismiss() },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}
