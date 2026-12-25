package com.alsoapp.aim

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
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
import com.aim.feature.contacts.AddFriendScreen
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
    val inviteUrl: String = "",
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
                    inviteUrl = inviteUrlFrom(it),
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

    private fun inviteUrlFrom(rawIntent: Intent?): String {
        val data = rawIntent?.data?.toString().orEmpty()
        if (data.isBlank()) return ""
        return (com.aim.feature.qr.util.InviteQrParser.parse(data) as? com.aim.feature.qr.util.InviteParseResult.Valid)?.canonicalUrl.orEmpty()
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
    val fontScale by viewModel.effectiveFontScale.collectAsState()
    val unread by viewModel.totalUnread.collectAsState()
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) { "light" -> false; "dark" -> true; else -> systemDark }
    AimTheme(darkTheme = darkTheme, fontScale = fontScale) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            when (val s = session) {
                is SessionState.Loading -> Box(Modifier.fillMaxSize()) { AimLoading("正在恢复登录状态…") }
                is SessionState.SignedOut -> {
                    // 登录页上点《用户协议》/《隐私政策》：整页切到条款页，返回即回登录页
                    var legalDoc by remember { mutableStateOf(0) }
                    AuthScreen(
                        appName = androidx.compose.ui.res.stringResource(com.alsoapp.aim.R.string.app_name),
                        allowEndpointEdit = BuildConfig.AIM_ALLOW_ENDPOINT_EDIT,
                        onOpenTerms = { legalDoc = 1 },
                        onOpenPrivacy = { legalDoc = 2 },
                    )
                    when (legalDoc) {
                        1 -> Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            com.aim.feature.profile.UserAgreementScreen(onBack = { legalDoc = 0 })
                        }
                        2 -> Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            com.aim.feature.profile.PrivacyPolicyScreen(onBack = { legalDoc = 0 })
                        }
                    }
                }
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
        if (launch.inviteUrl.isNotBlank()) {
            consumedLaunchToken = launch.token
            navController.navigate("invite?url=${android.net.Uri.encode(launch.inviteUrl)}") { launchSingleTop = true }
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
                    onOpenAddFriend = { navController.navigate("addfriend") },
                    onOpenSystemNotices = { navController.navigate("system/notices") },
                    onOpenStickerMarket = { navController.navigate("sticker/market") },
                    onOpenStickerManage = { navController.navigate("sticker/manage") },
                )
            }
            composable("addfriend") {
                AddFriendScreen(
                    onBack = { navController.popBackStack() },
                    onOpenUser = { userID -> navController.navigate("contact/$userID") },
                    onOpenScan = { navController.navigate("scan") },
                )
            }
            composable("scan") {
                ScanScreen(
                    onBack = { navController.popBackStack() },
                    onOpenUser = { userID -> navController.navigate("contact/$userID") },
                    onOpenGroup = { groupID -> navController.navigate("group/$groupID") },
                    onLoginTicket = { ticket -> navController.navigate("login/scan?ticket=${android.net.Uri.encode(ticket)}") },
                    onOpenInvite = { inviteUrl ->
                        navController.navigate("invite?url=${android.net.Uri.encode(inviteUrl)}")
                    },
                )
            }
            composable("settings/account/devices") {
                com.aim.feature.profile.DevicesScreen(
                    onBack = { navController.popBackStack() },
                    onOpenScanLogin = { navController.navigate("scan") },
                )
            }
            composable("system/notices") {
                com.aim.feature.profile.SystemNotificationsScreen(
                    onBack = { navController.popBackStack() },
                )
            }
            composable(
                route = "login/scan?ticket={ticket}",
                arguments = listOf(androidx.navigation.navArgument("ticket") { defaultValue = "" }),
            ) { entry ->
                com.aim.feature.profile.ScanLoginScreen(
                    ticket = entry.arguments?.getString("ticket").orEmpty(),
                    onBack = { navController.popBackStack() },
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
                    onOpenDevices = { navController.navigate("settings/account/devices") },
                )
            }
            composable("profile/info") {
                ProfileInfoScreen(
                    onBack = { navController.popBackStack() },
                    onOpenMyQr = { navController.navigate("profile/qr") },
                )
            }
            composable("profile/qr") {
                com.aim.feature.qr.ui.MyQRCodeScreen(onBack = { navController.popBackStack() })
            }
            composable("sticker/market") {
                com.aim.feature.sticker.StickerMarketScreen(
                    onBack = { navController.popBackStack() },
                    onOpenDetail = { packID -> navController.navigate("sticker/pack/$packID") },
                    onOpenManage = { navController.navigate("sticker/manage") { launchSingleTop = true } },
                )
            }
            composable(
                route = "sticker/pack/{packID}",
                arguments = listOf(androidx.navigation.navArgument("packID") { type = androidx.navigation.NavType.StringType }),
            ) { entry ->
                com.aim.feature.sticker.StickerPackDetailScreen(
                    packID = entry.arguments?.getString("packID").orEmpty(),
                    onBack = { navController.popBackStack() },
                )
            }
            composable("sticker/manage") {
                com.aim.feature.sticker.StickerManageScreen(
                    onBack = { navController.popBackStack() },
                    onOpenMarket = { navController.navigate("sticker/market") { launchSingleTop = true } },
                    onOpenDetail = { packID -> navController.navigate("sticker/pack/$packID") },
                )
            }
            composable("settings/general") {
                GeneralSettingsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenFontSize = { navController.navigate("settings/general/font") },
                    onOpenDiscoveryManage = { navController.navigate("settings/general/discovery") },
                )
            }
            composable("settings/general/discovery") {
                com.aim.feature.discovery.DiscoveryManageScreen(onBack = { navController.popBackStack() })
            }
            composable("settings/general/font") {
                com.aim.feature.profile.FontSizeScreen(onBack = { navController.popBackStack() })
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
                val sdkCoreVersion by viewModel.sdkCoreVersion.collectAsState()
                val updateState by viewModel.updateState.collectAsState()
                LaunchedEffect(Unit) { viewModel.refreshSdkCoreVersion() }
                AboutScreen(
                    appName = BuildConfig.AIM_APP_NAME,
                    appVersion = BuildConfig.AIM_APP_VERSION,
                    sdkCoreVersion = sdkCoreVersion,
                    envLabel = BuildConfig.AIM_ENV_LABEL,
                    onBack = { navController.popBackStack() },
                    onOpenTerms = { navController.navigate("settings/legal/terms") },
                    onOpenPrivacyPolicy = { navController.navigate("settings/legal/privacy") },
                    buildNumber = BuildConfig.AIM_BUILD_NUMBER,
                    updateState = updateState,
                    onCheckUpdate = viewModel::checkForUpdates,
                    onSkipUpdate = viewModel::skipUpdateVersion,
                    onDismissUpdate = viewModel::dismissUpdateDialog,
                    onReopenUpdate = viewModel::reopenUpdateDialog,
                    onClearUpdateMessage = viewModel::clearUpdateMessage,
                )
            }
            composable("settings/legal/terms") {
                com.aim.feature.profile.UserAgreementScreen(onBack = { navController.popBackStack() })
            }
            composable("settings/legal/privacy") {
                com.aim.feature.profile.PrivacyPolicyScreen(onBack = { navController.popBackStack() })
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
                    onOpenUser = { uid ->
                        // 点自己头像进「我的资料」，点别人进对应资料页（好友/陌生人由资料页自行区分）
                        val self = (viewModel.session.value as? SessionState.SignedIn)?.user?.userID
                        if (uid == self) navController.navigate("profile/info") else navController.navigate("contact/$uid")
                    },
                    onOpenStickerMarket = { navController.navigate("sticker/market") },
                    onOpenStickerManage = { navController.navigate("sticker/manage") },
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
                    onOpenUser = { uid ->
                        val self = (viewModel.session.value as? SessionState.SignedIn)?.user?.userID
                        if (uid == self) navController.navigate("profile/info") else navController.navigate("contact/$uid")
                    },
                )
            }
            composable(
                route = "group/{groupID}/qr",
                arguments = listOf(navArgument("groupID") { type = NavType.StringType }),
            ) {
                com.aim.feature.qr.ui.GroupQRCodeScreen(onBack = { navController.popBackStack() })
            }
            composable(
                route = "invite?url={url}",
                arguments = listOf(navArgument("url") { type = NavType.StringType; defaultValue = "" }),
            ) {
                com.aim.feature.qr.ui.QRInvitePreviewScreen(
                    onBack = { navController.popBackStack() },
                    onOpenGroupChat = { groupID ->
                        navController.navigate("chat/${com.aim.core.model.ConversationIds.group(groupID)}") { launchSingleTop = true }
                    },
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
    onOpenAddFriend: () -> Unit,
    onOpenSystemNotices: () -> Unit = {},
    onOpenStickerMarket: () -> Unit = {},
    onOpenStickerManage: () -> Unit = {},
) {
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.CHATS.name) }
    var addFriendRequest by remember { mutableStateOf(false) }
    // 再次点击「消息」tab：回到列表顶部（微信交互）
    var chatsScrollTop by remember { mutableIntStateOf(0) }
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
                        scrollTopSignal = chatsScrollTop,
                        onAddFriend = { onOpenAddFriend() },
                        onOpenSystemNotices = onOpenSystemNotices,
                    )
                    MainTab.CONTACTS -> ContactsScreen(
                        onOpenChat = onOpenChat,
                        onOpenContact = onOpenContact,
                        onOpenGroup = onOpenGroup,
                        onOpenScan = onOpenScan,
                        onOpenAddFriend = onOpenAddFriend,
                        addFriendRequest = addFriendRequest,
                        onAddFriendRequestConsumed = { addFriendRequest = false },
                    )
                    MainTab.DISCOVERY -> DiscoveryScreen(onOpenScan = onOpenScan)
                    MainTab.PROFILE -> ProfileScreen(
                        onOpenSettings = onOpenSettings,
                        onOpenProfileInfo = onOpenProfileInfo,
                        onOpenMyQr = onOpenMyQr,
                        onOpenCallHistory = onOpenCallHistory,
                        onOpenScan = onOpenScan,
                        onOpenStickerMarket = onOpenStickerMarket,
                        onOpenStickerManage = onOpenStickerManage,
                    )
                }
            }
        }
        AimBottomBar(
            selected = tab,
            unreadCount = unreadCount,
            onSelect = { picked ->
                // 已选中「消息」时再次点击：回到列表顶部（微信交互）
                if (picked == MainTab.CHATS && tab == MainTab.CHATS) {
                    chatsScrollTop++
                } else {
                    selectedTab = picked.name
                }
            },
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
        shadowElevation = 0.dp,
    ) {
        Column {
        // 底栏与内容之间一条细分割线，靠灰底形成层次，不再用阴影
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.7.dp)
                .background(MaterialTheme.colorScheme.outlineVariant),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                // 底栏给足高度：图标 + 角标 + 文字的完整高度，点击区域 ≥56dp
                .height(58.dp),
        ) {
            MainTab.entries.forEach { item ->
                val isSelected = item == selected
                val tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                // 圆形涟漪：按住时半径从 0 向四周扩散，松手收回，圆形裁剪在格子里
                val ripple = remember { Animatable(0f) }
                LaunchedEffect(pressed) {
                    if (pressed) {
                        ripple.snapTo(0f)
                        ripple.animateTo(1f, tween(durationMillis = 320))
                    } else {
                        ripple.animateTo(0f, tween(durationMillis = 260))
                    }
                }
                val rippleColor = MaterialTheme.colorScheme.onSurfaceVariant
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clipToBounds()
                        .clickable(
                            interactionSource = interaction,
                            // 关掉默认方块灰底，用自己的圆形水波纹
                            indication = null,
                            onClick = { onSelect(item) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.matchParentSize()) {
                        if (ripple.value > 0.001f) {
                            val maxRadius = size.height * 0.5f
                            drawCircle(
                                color = rippleColor.copy(alpha = 0.11f * (1f - 0.4f * ripple.value)),
                                radius = maxRadius * ripple.value,
                                center = Offset(size.width / 2f, size.height * 0.46f),
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(
                            tabIcon(item),
                            contentDescription = item.label,
                            tint = tint,
                            modifier = Modifier.size(24.dp),
                        )
                        // 图标与文字间距 4dp（设计规范）
                        Spacer(Modifier.height(4.dp))
                        Text(
                            item.label,
                            color = tint,
                            fontSize = 12.sp,
                            lineHeight = 14.sp,
                            fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                            maxLines = 1,
                        )
                    }
                    if (item == MainTab.CHATS && unreadCount > 0) {
                        // 角标锚在整格顶部而不是图标上，距离底栏顶边固定 6dp，数字不会被裁掉
                        AimBadge(
                            count = unreadCount,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .offset(x = 15.dp, y = 6.dp),
                        )
                    }
                }
            }
        }
        }
    }
}

private fun tabIcon(tab: MainTab): androidx.compose.ui.graphics.vector.ImageVector = when (tab) {
    // 消息 tab 用设计提供的 SVG（内置 ImageVector），tint 跟随选中/未选中颜色
    MainTab.CHATS -> com.aim.core.design.icons.AimTabIcons.Message
    MainTab.CONTACTS -> Icons.Rounded.People
    MainTab.DISCOVERY -> Icons.Rounded.Explore
    MainTab.PROFILE -> Icons.Rounded.Person
}
