package `in`.anshul.finances

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import `in`.anshul.finances.capture.InboxScanner
import `in`.anshul.finances.data.Prefs
import `in`.anshul.finances.engine.Ingest
import `in`.anshul.finances.notify.Notifier
import `in`.anshul.finances.sync.Sync
import `in`.anshul.finances.ui.AccountDetailScreen
import `in`.anshul.finances.ui.AccountsScreen
import `in`.anshul.finances.ui.AppData
import `in`.anshul.finances.ui.CapturesScreen
import `in`.anshul.finances.ui.DebtsScreen
import `in`.anshul.finances.ui.WeekScreen
import `in`.anshul.finances.ui.GuideScreen
import `in`.anshul.finances.ui.HistoryScreen
import `in`.anshul.finances.ui.HomeScreen
import `in`.anshul.finances.ui.LocalApp
import `in`.anshul.finances.ui.LockScreen
import `in`.anshul.finances.ui.PlanScreen
import `in`.anshul.finances.ui.SettingsScreen
import `in`.anshul.finances.ui.SetupFlow
import `in`.anshul.finances.ui.TxEditScreen
import `in`.anshul.finances.ui.icons.AppIcons
import `in`.anshul.finances.ui.theme.FinancesTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val target = mutableStateOf<String?>(null)
    private val locked = mutableStateOf(false)
    private var stoppedAt = 0L
    private lateinit var prefs: Prefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        prefs = Prefs(this)
        locked.value = prefs.setupDone && prefs.lockEnabled && prefs.hasPin
        target.value = intent?.getStringExtra(Notifier.EXTRA_OPEN)
        val data = AppData(applicationContext)
        setContent {
            var dynamic by remember { mutableStateOf(prefs.dynamicColor) }
            var setup by remember { mutableStateOf(prefs.setupDone) }
            CompositionLocalProvider(LocalApp provides data) {
                FinancesTheme(dynamic = dynamic) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        when {
                            !setup -> SetupFlow(onDone = { setup = true })
                            locked.value -> LockScreen(prefs) { locked.value = false }
                            else -> Main(
                                target = target.value, onTargetHandled = { target.value = null },
                                onDynamicColor = { dynamic = it }, onDisconnected = { setup = false },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(Notifier.EXTRA_OPEN)?.let { target.value = it }
    }

    override fun onStart() {
        super.onStart()
        if (stoppedAt > 0 && SystemClock.elapsedRealtime() - stoppedAt > 60_000 && prefs.lockEnabled && prefs.hasPin && prefs.setupDone) {
            locked.value = true
        }
        if (prefs.setupDone) {
            val ctx = applicationContext
            lifecycleScope.launch {
                InboxScanner.catchUp(ctx)
                Ingest.resolvePending(ctx)
                Sync.run(ctx)
                `in`.anshul.finances.widget.Widget.refresh(ctx)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        stoppedAt = SystemClock.elapsedRealtime()
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab("home", "Home", AppIcons.Home),
    Tab("history", "History", AppIcons.History),
    Tab("accounts", "Accounts", AppIcons.Wallet),
    Tab("plan", "Plan", AppIcons.Plan),
)

@Composable
private fun Main(target: String?, onTargetHandled: () -> Unit, onDynamicColor: (Boolean) -> Unit, onDisconnected: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: "home"
    val base = route.substringBefore("?").substringBefore("/")
    val showBar = base in TABS.map { it.route }

    LaunchedEffect(target) {
        val t = target ?: return@LaunchedEffect
        when {
            t.startsWith("tx:") -> nav.navigate("tx/" + t.removePrefix("tx:"))
            t == "plan" -> nav.go("plan?tab=0")
            t == "budgets" -> nav.go("plan?tab=1")
            t == "accounts" -> nav.go("accounts")
            t == "subs" -> nav.go("plan?tab=3")
            t == "week" -> nav.navigate("week")
            t == "debts" -> nav.navigate("debts")
            t == "add" -> nav.navigate("tx/new")
            t == "home" -> nav.go("home")
        }
        onTargetHandled()
    }

    Scaffold(
        bottomBar = {
            if (showBar) NavigationBar {
                TABS.forEach { tab ->
                    NavigationBarItem(
                        selected = base == tab.route,
                        onClick = { nav.go(tab.route) },
                        icon = { Icon(tab.icon, null) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            nav, startDestination = "home", modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
            enterTransition = { fadeIn() }, exitTransition = { fadeOut() },
        ) {
            composable("home") {
                HomeScreen(
                    onAdd = { nav.navigate("tx/new") },
                    onOpenTx = { nav.navigate("tx/$it") },
                    onHistory = { f -> nav.go("history?filter=$f") },
                    onAccounts = { nav.go("accounts") },
                    onPlan = { t -> nav.go("plan?tab=$t") },
                    onSettings = { nav.navigate("settings") },
                    onDebts = { nav.navigate("debts") },
                    onWeek = { nav.navigate("week") },
                )
            }
            composable("history?filter={filter}", arguments = listOf(navArgument("filter") { type = NavType.StringType; defaultValue = "" })) { e ->
                HistoryScreen(e.arguments?.getString("filter").orEmpty(), onOpenTx = { nav.navigate("tx/$it") }, onAdd = { nav.navigate("tx/new") })
            }
            composable("accounts") { AccountsScreen(onOpen = { nav.navigate("account/$it") }, onDebts = { nav.navigate("debts") }) }
            composable("debts") { DebtsScreen(onBack = { nav.popBackStack() }, onOpenAccount = { nav.navigate("account/$it") }) }
            composable("week") {
                WeekScreen(onBack = { nav.popBackStack() }, onOpenTx = { nav.navigate("tx/$it") }, onAccounts = { nav.go("accounts") })
            }
            composable("plan?tab={tab}", arguments = listOf(navArgument("tab") { type = NavType.IntType; defaultValue = 0 })) { e ->
                PlanScreen(e.arguments?.getInt("tab") ?: 0)
            }
            composable("tx/{id}") { e -> TxEditScreen(e.arguments?.getString("id") ?: "new", onDone = { nav.popBackStack() }) }
            composable("account/{id}") { e ->
                AccountDetailScreen(e.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() }, onOpenTx = { nav.navigate("tx/$it") })
            }
            composable("settings") {
                SettingsScreen(
                    onBack = { nav.popBackStack() }, onCaptures = { nav.navigate("captures") }, onGuide = { nav.navigate("guide") },
                    onDynamicColor = onDynamicColor, onDisconnected = onDisconnected,
                )
            }
            composable("captures") { CapturesScreen(onBack = { nav.popBackStack() }, onOpenTx = { nav.navigate("tx/$it") }) }
            composable("guide") { GuideScreen(onBack = { nav.popBackStack() }) }
        }
    }
}

/** Switches tab without stacking copies of the same screen. */
private fun NavHostController.go(route: String) {
    navigate(route) {
        popUpTo(graph.startDestinationId) { saveState = false }
        launchSingleTop = true
    }
}
