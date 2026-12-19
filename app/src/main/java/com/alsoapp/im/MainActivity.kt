package com.alsoapp.im

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.aim.core.common.AimAppState
import com.aim.core.common.CallActionReceiver
import com.aim.core.design.components.AimBadge
import com.aim.core.design.components.AimLoading
import com.aim.core.design.theme.AimTheme
import com.aim.core.notification.NotificationHelper
import com.aim.core.rtc.CallRepository
import com.aim.core.sdk.AuthRepository
import com.aim.core.sdk.SessionState
import com.aim.feature.auth.AuthScreen
import com.aim.feature.calls.CallHistoryScreen
import com.aim.feature.calls.CallScreen
import com.aim.feature.calls.FloatingCallWindow
import com.aim.feature.calls.GroupCallPickerSheet
import com.aim.feature.calls.IncomingCallOverlay
import com.aim.feature.chat.ChatScreen
import com.aim.feature.contacts.ContactDetailScreen
import com.aim.feature.contacts.ContactsScreen
import com.aim.feature.contacts.GroupDetailScreen
import com.aim.feature.conversations.ConversationsScreen
import com.aim.feature.discovery.DiscoveryScreen
import com.aim.feature.profile.AboutScreen
import com.aim.feature.profile.AccountSecurityScreen
import com.aim.feature.profile.BlacklistScreen
import com.aim.feature.profile.ChatSettingsScreen
import com.aim.feature.profile.GeneralSettingsScreen
import com.aim.feature.profile.HelpSettingsScreen
import com.aim.feature.profile.NotificationSettingsScreen
import com.aim.feature.profile.PermissionSettingsScreen
import com.aim.feature.profile.PrivacySettingsScreen
import com.aim.feature.profile.ProfileInfoScreen
import com.aim.feature.profile.ProfileScreen
import com.aim.feature.profile.ServerConfigScreen
import com.aim.feature.profile.SettingsScreen
import com.aim.feature.profile.StorageSettingsScreen
import com.aim.feature.search.SearchScreen
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/** Parsed deep-link/notification target; token lets each new Intent be handled exactly once. */
data class NotificationLaunch(
    val token: Int,
    val accountID: String = "",
    val conversationID: String = "",
    val openCall: Boolean = false,
)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var notificationHelper: NotificationHelper
    @Inject lateinit var callRepository: CallRepository
    @Inject lateinit var authRepository: AuthRepository

    private val intentState = mutableStateOf<Intent?>(null)
    private val intentToken = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleAcceptAction(intent)
        intentState.value = intent
        setContent {
            val currentIntent = intentState.value
            val token = intentToken.intValue
            val launch = currentIntent?.let {
                NotificationLaunch(
                    token = token,
                    accountID = it.getStringExtra(NotificationHelper.EXTRA_ACCOUNT_ID).orEmpty(),
                    conversationID = it.getStringExtra(NotificationHelper.EXTRA_CONVERSATION_ID).orEmpty(),
                    openCall = it.getBooleanExtra("openCall", false),
                )
            }
            AimApp(
                openCallFromNotification = launch?.openCall == true,
                notificationLaunch = launch,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleAcceptAction(intent)
        setIntent(Intent(intent).apply { action = null })
        intentState.value = intent
        intentToken.intValue += 1
    }

    /** Accept action from an incoming-call notification: wait for session restore, then use real SDK. */
    private fun handleAcceptAction(rawIntent: Intent?) {
        if (rawIntent?.action != CallActionReceiver.ACTION_ACCEPT_CALL) return
        val accountID = rawIntent.getStringExtra(CallActionReceiver.EXTRA_ACCOUNT_ID).orEmpty()
        val callID = rawIntent.getStringExtra(CallActionReceiver.EXTRA_CALL_ID).orEmpty()
        val groupCall = rawIntent.getBooleanExtra(CallActionReceiver.EXTRA_GROUP_CALL, false)
        if (accountID.isBlank() || callID.isBlank()) return
        rawIntent.action = null
        lifecycleScope.launch {
            val signedIn = withTimeoutOrNull(9000) {
                authRepository.state.filterIsInstance<SessionState.SignedIn>().firstOrNull { it.user.userID == accountID }
            }
            if (signedIn != null) {
                callRepository.acceptFromNotification(accountID, callID, groupCall)
            }
            notificationHelper.cancelIncomingCall(accountID)
        }
    }
}

@Composable
fun AimApp(
    openCallFromNotification: Boolean = false,
    notificationLaunch: NotificationLaunch? = null,
    viewModel: AppViewModel = hiltViewModel(),
) {
    val session by viewModel.session.collectAsState()
    val themeMode by viewModel.themeMode.collectAsState()
    val unread by viewModel.totalUnread.collectAsState()
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) { "light" -> false; "dark" -> true; else -> systemDark }
    AimTheme(darkTheme = darkTheme) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            when (val s = session) {
                is SessionState.Loading -> Box(Modifier.fillMaxSize()) { AimLoading("正在恢复登录状态…") }
                is SessionState.SignedOut -> AuthScreen(allowEndpointEdit = BuildConfig.AIM_ALLOW_ENDPOINT_EDIT)
                is SessionState.SignedIn -> MainNavigation(
                    viewModel = viewModel,
                    unreadCount = unread,
                    openCallFromNotification = openCallFromNotification,
                    notificationLaunch = notificationLaunch,
                )
            }
        }
    }
}

@Composable
private fun MainNavigation(
    viewModel: AppViewModel,
    unreadCount: Int,
    openCallFromNotification: Boolean,
    notificationLaunch: NotificationLaunch?,
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val session by viewModel.session.collectAsState()
    val me = (session as? SessionState.SignedIn)?.user?.userID.orEmpty()
    LaunchedEffect(me) {
        if (me.isNotBlank()) viewModel.onHomeEntered(me)
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route.orEmpty()
    val currentConversationID = if (currentRoute == "chat/{conversationID}") {
        backStackEntry?.arguments?.getString("conversationID").orEmpty()
    } else ""
    val calls by viewModel.calls.collectAsState()
    val active = calls.active
    val incoming = calls.incoming
    var lastAutoOpenedCallID by rememberSaveable { mutableStateOf("") }
    var consumedLaunchToken by rememberSaveable { mutableIntStateOf(-1) }
    var groupCallPicker by remember { mutableStateOf<GroupCallRequest?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val permissionScope = rememberCoroutineScope()
    var pendingCallAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingCallVideo by remember { mutableStateOf(false) }
    val callPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val action = pendingCallAction
        pendingCallAction = null
        val granted = result.isNotEmpty() && result.values.all { it }
        if (granted) {
            action?.invoke()
        } else {
            permissionScope.launch {
                snackbarHostState.showSnackbar(
                    if (pendingCallVideo) "需要麦克风和摄像头权限才能进行视频通话" else "需要麦克风权限才能进行语音通话",
                )
            }
        }
    }

    // Runtime permissions are requested only when the user actually starts/accepts a call, never
    // automatically on login. Denial is reported with a snackbar and is not re-prompted in a loop.
    fun runWithCallPermissions(video: Boolean, action: () -> Unit) {
        val needed = buildList {
            add(android.Manifest.permission.RECORD_AUDIO)
            if (video) add(android.Manifest.permission.CAMERA)
        }
        val allGranted = needed.all {
            context.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (allGranted) {
            action()
        } else {
            pendingCallVideo = video
            pendingCallAction = action
            callPermissionLauncher.launch(needed.toTypedArray())
        }
    }

    LaunchedEffect(calls.error) {
        val err = calls.error
        if (!err.isNullOrBlank()) {
            snackbarHostState.showSnackbar(err)
            viewModel.clearCallError()
        }
    }

    // Auto-open only when a brand-new active call appears; minimizing keeps the call running.
    LaunchedEffect(active?.callID) {
        val id = active?.callID.orEmpty()
        if (id.isBlank()) {
            lastAutoOpenedCallID = ""
            return@LaunchedEffect
        }
        if (currentRoute != "call" && id != lastAutoOpenedCallID) {
            lastAutoOpenedCallID = id
            navController.navigate("call") { launchSingleTop = true }
        }
    }
    LaunchedEffect(openCallFromNotification, active?.callID) {
        if (openCallFromNotification && active != null && currentRoute != "call") {
            navController.navigate("call") { launchSingleTop = true }
        }
    }

    // Notification click routing: account-isolated and consumed once per Intent.
    LaunchedEffect(notificationLaunch?.token, me) {
        val launch = notificationLaunch ?: return@LaunchedEffect
        if (me.isBlank() || consumedLaunchToken == launch.token) return@LaunchedEffect
        if (launch.accountID.isNotBlank() && launch.accountID != me) {
            consumedLaunchToken = launch.token
            return@LaunchedEffect
        }
        if (launch.conversationID.isNotBlank()) {
            consumedLaunchToken = launch.token
            navController.navigate("chat/${launch.conversationID}") { launchSingleTop = true }
        }
    }

    LaunchedEffect(currentConversationID, me) {
        AimAppState.currentConversationID = currentConversationID.takeIf { it.isNotBlank() }
        if (currentConversationID.isNotBlank() && me.isNotBlank()) {
            viewModel.clearConversationNotification(me, currentConversationID)
        }
    }
    DisposableEffect(Unit) {
        onDispose { AimAppState.currentConversationID = null }
    }

    Box(Modifier.fillMaxSize()) {
        NavHost(navController = navController, startDestination = "main") {
            composable("main") {
                MainTabs(
                    unreadCount = unreadCount,
                    onOpenChat = { conversationID -> navController.navigate("chat/$conversationID") },
                    onOpenSearch = { navController.navigate("search") },
                    onOpenContact = { userID -> navController.navigate("contact/$userID") },
                    onOpenGroup = { groupID -> navController.navigate("group/$groupID") },
                    onOpenCallHistory = { navController.navigate("calls") },
                    onOpenScan = { navController.navigate("scan") },
                    onOpenSettings = { navController.navigate("settings") },
                    onOpenProfileInfo = { navController.navigate("profile/info") },
                    onOpenMyQr = { navController.navigate("profile/qr") },
                )
            }
            composable("scan") {
                ScanScreen(
                    onBack = { navController.popBackStack() },
                    onOpenUser = { userID -> navController.navigate("contact/$userID") },
                    onOpenGroup = { groupID -> navController.navigate("group/$groupID") },
                )
            }
            composable("settings") {
                SettingsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenAccount = { navController.navigate("settings/account") },
                    onOpenNotifications = { navController.navigate("settings/notifications") },
                    onOpenChat = { navController.navigate("settings/chat") },
                    onOpenPrivacy = { navController.navigate("settings/privacy") },
                    onOpenGeneral = { navController.navigate("settings/general") },
                    onOpenStorage = { navController.navigate("settings/storage") },
                    onOpenHelp = { navController.navigate("settings/help") },
                    onOpenAbout = { navController.navigate("settings/about") },
                    onOpenServerConfig = { navController.navigate("settings/server") },
                    showServerConfig = BuildConfig.AIM_ALLOW_ENDPOINT_EDIT,
                )
            }
            composable("settings/account") {
                AccountSecurityScreen(
                    onBack = { navController.popBackStack() },
                    onOpenProfileInfo = { navController.navigate("profile/info") },
                )
            }
            composable("profile/info") {
                ProfileInfoScreen(
                    onBack = { navController.popBackStack() },
                    onOpenMyQr = { navController.navigate("profile/qr") },
                )
            }
            composable("profile/qr") {
                ProfileQrScreen(onBack = { navController.popBackStack() }, onOpenScan = { navController.navigate("scan") })
            }
            composable("settings/general") {
                GeneralSettingsScreen(onBack = { navController.popBackStack() })
            }
            composable("settings/notifications") {
                NotificationSettingsScreen(onBack = { navController.popBackStack() })
            }
            composable("settings/chat") {
                ChatSettingsScreen(onBack = { navController.popBackStack() })
            }
            composable("settings/storage") {
                StorageSettingsScreen(onBack = { navController.popBackStack() })
            }
            composable("settings/help") {
                HelpSettingsScreen(onBack = { navController.popBackStack() })
            }
            composable("settings/privacy") {
                PrivacySettingsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenBlacklist = { navController.navigate("settings/privacy/blacklist") },
                    onOpenPermissions = { navController.navigate("settings/privacy/permissions") },
                )
            }
            composable("settings/privacy/blacklist") {
                BlacklistScreen(onBack = { navController.popBackStack() })
            }
            composable("settings/privacy/permissions") {
                PermissionSettingsScreen(onBack = { navController.popBackStack() })
            }
            composable("settings/server") {
                // 生产包不注册任何服务地址配置入口，即使被深链直接打开也立即退回。
                if (BuildConfig.AIM_ALLOW_ENDPOINT_EDIT) {
                    ServerConfigScreen(onBack = { navController.popBackStack() })
                } else {
                    LaunchedEffect(Unit) { navController.popBackStack() }
                }
            }
            composable("settings/about") {
                AboutScreen(
                    appVersion = BuildConfig.AIM_APP_VERSION,
                    appBuild = BuildConfig.VERSION_CODE.toString(),
                    envLabel = BuildConfig.AIM_ENV_LABEL,
                    onBack = { navController.popBackStack() },
                )
            }
            composable("calls") {
                CallHistoryScreen(
                    onBack = { navController.popBackStack() },
                    onOpenContact = { userID -> navController.navigate("contact/$userID") },
                    onOpenGroup = { groupID -> navController.navigate("group/$groupID") },
                    onCallBack = { peerID, video -> runWithCallPermissions(video) { viewModel.startSingle(peerID, video) } },
                )
            }
            composable(
                route = "chat/{conversationID}",
                arguments = listOf(navArgument("conversationID") { type = NavType.StringType }),
            ) {
                ChatScreen(
                    onBack = { navController.popBackStack() },
                    onOpenInfo = { conversationID, isGroup, peerID ->
                        val self = (viewModel.session.value as? SessionState.SignedIn)?.user?.userID
                        when {
                            isGroup -> navController.navigate("group/$peerID")
                            peerID == self -> navController.navigate("profile/info")
                            else -> navController.navigate("contact/$peerID")
                        }
                    },
                    onStartVoiceCall = { peerID -> runWithCallPermissions(false) { viewModel.startSingle(peerID, false) } },
                    onStartVideoCall = { peerID -> runWithCallPermissions(true) { viewModel.startSingle(peerID, true) } },
                    onStartGroupCall = { groupID, video -> groupCallPicker = GroupCallRequest(groupID, video) },
                    onOpenUser = { uid -> navController.navigate("contact/$uid") },
                )
            }
            composable(
                route = "contact/{userID}",
                arguments = listOf(navArgument("userID") { type = NavType.StringType }),
            ) {
                ContactDetailScreen(
                    onBack = { navController.popBackStack() },
                    onOpenChat = { conversationID -> navController.navigate("chat/$conversationID") },
                    onStartVoiceCall = { peerID -> runWithCallPermissions(false) { viewModel.startSingle(peerID, false) } },
                    onStartVideoCall = { peerID -> runWithCallPermissions(true) { viewModel.startSingle(peerID, true) } },
                )
            }
            composable(
                route = "group/{groupID}",
                arguments = listOf(navArgument("groupID") { type = NavType.StringType }),
            ) { entry ->
                val groupID = entry.arguments?.getString("groupID").orEmpty()
                GroupDetailScreen(
                    onBack = { navController.popBackStack() },
                    onOpenChat = { conversationID -> navController.navigate("chat/$conversationID") },
                    onStartGroupCall = { gid, video -> groupCallPicker = GroupCallRequest(gid, video) },
                    onOpenGroupQr = { navController.navigate("group/$groupID/qr") },
                )
            }
            composable(
                route = "group/{groupID}/qr",
                arguments = listOf(navArgument("groupID") { type = NavType.StringType }),
            ) { entry ->
                GroupQrScreen(
                    groupID = entry.arguments?.getString("groupID").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onOpenScan = { navController.navigate("scan") },
                )
            }
            composable("search") {
                SearchScreen(
                    onBack = { navController.popBackStack() },
                    onOpenConversation = { conversationID -> navController.navigate("chat/$conversationID") },
                    onOpenContact = { userID -> navController.navigate("contact/$userID") },
                    onOpenGroup = { groupID -> navController.navigate("group/$groupID") },
                )
            }
            composable("call") {
                CallScreen(onBack = { navController.popBackStack() })
            }
        }

        // In-app floating call window: visible above all routes while a call is active and minimized.
        val showFloating = active != null && !active.phase.isTerminal && currentRoute != "call"
        if (showFloating && active != null) {
            FloatingCallWindow(
                active = active,
                onRestore = { navController.navigate("call") { launchSingleTop = true } },
                onHangup = { viewModel.hangupActive() },
            )
        }

        // Incoming call overlay is shown above all routes while there is no active call screen.
        if (incoming != null && active == null && currentRoute != "call") {
            IncomingCallOverlay(
                incoming = incoming,
                onAccept = { runWithCallPermissions(incoming.video) { viewModel.acceptIncoming(incoming) } },
                onReject = { viewModel.rejectIncoming(incoming) },
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 76.dp),
        )

        groupCallPicker?.let { req ->
            GroupCallPickerSheet(
                groupID = req.groupID,
                video = req.video,
                onDismiss = { groupCallPicker = null },
                onConfirm = { selectedIds ->
                    val picker = req
                    groupCallPicker = null
                    runWithCallPermissions(picker.video) {
                        viewModel.startGroup(picker.groupID, selectedIds, picker.video)
                    }
                },
            )
        }
    }
}

private data class GroupCallRequest(val groupID: String, val video: Boolean)

private enum class MainTab(val label: String, val route: String) {
    CHATS("消息", "chats"),
    CONTACTS("通讯录", "contacts"),
    DISCOVERY("发现", "discovery"),
    PROFILE("我的", "profile"),
}

@Composable
private fun MainTabs(
    unreadCount: Int,
    onOpenChat: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenContact: (String) -> Unit,
    onOpenGroup: (String) -> Unit,
    onOpenCallHistory: () -> Unit,
    onOpenScan: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenProfileInfo: () -> Unit,
    onOpenMyQr: () -> Unit,
) {
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.CHATS.name) }
    var addFriendRequest by remember { mutableStateOf(false) }
    val tab = runCatching { MainTab.valueOf(selectedTab) }.getOrDefault(MainTab.CHATS)
    val saveableStateHolder = rememberSaveableStateHolder()

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            saveableStateHolder.SaveableStateProvider(tab.name) {
                when (tab) {
                    MainTab.CHATS -> ConversationsScreen(
                        onOpenChat = onOpenChat,
                        onOpenSearch = onOpenSearch,
                        onOpenScan = onOpenScan,
                        onAddFriend = {
                            selectedTab = MainTab.CONTACTS.name
                            addFriendRequest = true
                        },
                    )
                    MainTab.CONTACTS -> ContactsScreen(
                        onOpenChat = onOpenChat,
                        onOpenContact = onOpenContact,
                        onOpenGroup = onOpenGroup,
                        onOpenScan = onOpenScan,
                        addFriendRequest = addFriendRequest,
                        onAddFriendRequestConsumed = { addFriendRequest = false },
                    )
                    MainTab.DISCOVERY -> DiscoveryScreen()
                    MainTab.PROFILE -> ProfileScreen(
                        onOpenSettings = onOpenSettings,
                        onOpenProfileInfo = onOpenProfileInfo,
                        onOpenMyQr = onOpenMyQr,
                        onOpenCallHistory = onOpenCallHistory,
                        onOpenScan = onOpenScan,
                    )
                }
            }
        }
        AimBottomBar(
            selected = tab,
            unreadCount = unreadCount,
            onSelect = { selectedTab = it.name },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

/**
 * Custom WeChat-style bottom bar. Each entry is one clickable unit covering icon + label,
 * so a single tap anywhere on the icon or the text ripples and selects the tab together.
 */
@Composable
private fun AimBottomBar(
    selected: MainTab,
    unreadCount: Int,
    onSelect: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 8.dp,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(56.dp),
        ) {
            MainTab.entries.forEach { item ->
                val isSelected = item == selected
                val tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(onClick = { onSelect(item) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Box {
                            Icon(
                                tabIcon(item),
                                contentDescription = item.label,
                                tint = tint,
                                modifier = Modifier.size(24.dp),
                            )
                            if (item == MainTab.CHATS && unreadCount > 0) {
                                AimBadge(
                                    count = unreadCount,
                                    modifier = Modifier.offset(x = 11.dp, y = (-7).dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            item.label,
                            color = tint,
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

private fun tabIcon(tab: MainTab): androidx.compose.ui.graphics.vector.ImageVector = when (tab) {
    MainTab.CHATS -> Icons.Rounded.ChatBubble
    MainTab.CONTACTS -> Icons.Rounded.People
    MainTab.DISCOVERY -> Icons.Rounded.Explore
    MainTab.PROFILE -> Icons.Rounded.Person
}
