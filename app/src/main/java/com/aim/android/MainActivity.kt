package com.aim.android

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.aim.core.design.components.AimLoading
import com.aim.core.design.theme.AimTheme
import com.aim.core.sdk.SessionState
import com.aim.feature.auth.AuthScreen
import com.aim.feature.calls.CallHistoryScreen
import com.aim.feature.calls.CallScreen
import com.aim.feature.calls.IncomingCallOverlay
import com.aim.feature.chat.ChatScreen
import com.aim.feature.contacts.ContactDetailScreen
import com.aim.feature.contacts.ContactsScreen
import com.aim.feature.contacts.GroupDetailScreen
import com.aim.feature.conversations.ConversationsScreen
import com.aim.feature.discovery.DiscoveryScreen
import com.aim.feature.profile.ProfileScreen
import com.aim.feature.search.SearchScreen
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val openCallFromNotification = intent?.getBooleanExtra("openCall", false) == true
        setContent {
            AimEntry(openCallFromNotification = openCallFromNotification)
        }
    }
}

@Composable
fun AimApp(
    openCallFromNotification: Boolean = false,
    viewModel: AppViewModel = hiltViewModel(),
) {
    val session by viewModel.session.collectAsState()
    val themeMode by viewModel.themeMode.collectAsState()
    val calls by viewModel.calls.collectAsState()
    val unread by viewModel.totalUnread.collectAsState()
    val context = LocalContext.current
    val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    LaunchedEffect(session is SessionState.SignedIn) {
        if (session is SessionState.SignedIn) {
            val needed = mutableListOf<String>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) needed += Manifest.permission.POST_NOTIFICATIONS
            needed += Manifest.permission.RECORD_AUDIO
            needed += Manifest.permission.CAMERA
            val missing = needed.filter { context.checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
            if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
        }
    }

    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) { "light" -> false; "dark" -> true; else -> systemDark }
    AimTheme(darkTheme = darkTheme) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            when (val s = session) {
                is SessionState.Loading -> Box(Modifier.fillMaxSize()) { AimLoading("正在恢复登录状态…") }
                is SessionState.SignedOut -> AuthScreen()
                is SessionState.SignedIn -> MainNavigation(
                    viewModel = viewModel,
                    unreadCount = unread,
                    openCallFromNotification = openCallFromNotification,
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
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route.orEmpty()
    val calls by viewModel.calls.collectAsState()
    val active = calls.active
    val incoming = calls.incoming

    LaunchedEffect(active?.callID) {
        if (active != null && currentRoute != "call") navController.navigate("call") { launchSingleTop = true }
    }
    LaunchedEffect(openCallFromNotification) {
        if (openCallFromNotification && active != null && currentRoute != "call") navController.navigate("call") { launchSingleTop = true }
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
                    onCallBack = { peerID, video -> viewModel.startSingle(peerID, video) },
                    onOpenCallHistory = { navController.navigate("calls") },
                )
            }
            composable("calls") {
                CallHistoryScreen(
                    onCallBack = { peerID, video -> viewModel.startSingle(peerID, video) },
                    onBack = { navController.popBackStack() },
                )
            }
            composable(
                route = "chat/{conversationID}",
                arguments = listOf(navArgument("conversationID") { type = NavType.StringType }),
            ) {
                ChatScreen(
                    onBack = { navController.popBackStack() },
                    onOpenInfo = { conversationID, isGroup, peerID ->
                        if (isGroup) navController.navigate("group/$peerID") else navController.navigate("contact/$peerID")
                    },
                    onStartVoiceCall = { peerID -> viewModel.startSingle(peerID, false) },
                    onStartVideoCall = { peerID -> viewModel.startSingle(peerID, true) },
                    onStartGroupCall = { groupID, video -> viewModel.startGroup(groupID, video) },
                )
            }
            composable(
                route = "contact/{userID}",
                arguments = listOf(navArgument("userID") { type = NavType.StringType }),
            ) {
                ContactDetailScreen(
                    onBack = { navController.popBackStack() },
                    onOpenChat = { conversationID -> navController.navigate("chat/$conversationID") },
                    onStartVoiceCall = { peerID -> viewModel.startSingle(peerID, false) },
                    onStartVideoCall = { peerID -> viewModel.startSingle(peerID, true) },
                )
            }
            composable(
                route = "group/{groupID}",
                arguments = listOf(navArgument("groupID") { type = NavType.StringType }),
            ) {
                GroupDetailScreen(
                    onBack = { navController.popBackStack() },
                    onOpenChat = { conversationID -> navController.navigate("chat/$conversationID") },
                    onStartGroupCall = { groupID, video -> viewModel.startGroup(groupID, video) },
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

        // Incoming call overlay is shown above all routes while there is no active call screen.
        if (incoming != null && active == null && currentRoute != "call") {
            IncomingCallOverlay(
                incoming = incoming,
                onAccept = { viewModel.acceptIncoming(incoming) },
                onReject = { viewModel.rejectIncoming(incoming) },
            )
        }
    }
}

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
    onCallBack: (String, Boolean) -> Unit,
    onOpenCallHistory: () -> Unit,
) {
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.CHATS.name) }
    val tab = runCatching { MainTab.valueOf(selectedTab) }.getOrDefault(MainTab.CHATS)

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            when (tab) {
                MainTab.CHATS -> ConversationsScreen(onOpenChat = onOpenChat, onOpenSearch = onOpenSearch)
                MainTab.CONTACTS -> ContactsScreen(onOpenContact = onOpenContact, onOpenGroup = onOpenGroup)
                MainTab.DISCOVERY -> DiscoveryScreen(onOpenCallHistory = onOpenCallHistory)
                MainTab.PROFILE -> ProfileScreen(
                    appVersion = BuildConfig.AIM_APP_VERSION,
                    onLogoutDone = { selectedTab = MainTab.CHATS.name },
                )
            }
        }
        NavigationBar(
            modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            MainTab.entries.forEach { item ->
                NavigationBarItem(
                    selected = tab == item,
                    onClick = { selectedTab = item.name },
                    icon = {
                        BadgedBox(badge = {
                            if (item == MainTab.CHATS && unreadCount > 0) {
                                Badge { Text(if (unreadCount > 99) "99+" else "$unreadCount") }
                            }
                        }) {
                            Icon(tabIcon(item), contentDescription = item.label)
                        }
                    },
                    label = { Text(item.label) },
                )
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
