package ohi.andre.consolelauncher

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.ContextMenu
import android.view.ContextMenu.ContextMenuInfo
import androidx.activity.OnBackPressedCallback
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.OnApplyWindowInsetsListener
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import ohi.andre.consolelauncher.commands.CommandPermissions
import ohi.andre.consolelauncher.commands.tuixt.TuixtActivity
import ohi.andre.consolelauncher.commands.tuixt.TuixtDialog
import ohi.andre.consolelauncher.calculator.CalculatorEngine
import ohi.andre.consolelauncher.managers.terminal.RegexManager
import ohi.andre.consolelauncher.managers.preset.SpaceManager
import ohi.andre.consolelauncher.managers.terminal.TerminalManager
import ohi.andre.consolelauncher.managers.time.TimeManager
import ohi.andre.consolelauncher.managers.modules.ModuleManager
import ohi.andre.consolelauncher.managers.notifications.KeeperService
import ohi.andre.consolelauncher.managers.notifications.NotificationManager
import ohi.andre.consolelauncher.managers.notifications.NotificationService
import ohi.andre.consolelauncher.managers.onboarding.GuideManager
import ohi.andre.consolelauncher.managers.onboarding.StartupMenuManager
import ohi.andre.consolelauncher.managers.settings.LauncherSettings.invalidate
import ohi.andre.consolelauncher.managers.settings.LauncherSettings.refreshFromLoadedPrefs
import ohi.andre.consolelauncher.managers.settings.NotificationSettings.printToOutput
import ohi.andre.consolelauncher.managers.settings.NotificationSettings.showTerminal
import ohi.andre.consolelauncher.managers.xml.XMLPrefsManager
import ohi.andre.consolelauncher.managers.xml.options.Behavior
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.managers.xml.options.Ui
import ohi.andre.consolelauncher.tuils.LauncherSystemUi.applyFullscreen
import ohi.andre.consolelauncher.tuils.LauncherSystemUi.requestNoTitleIfFullscreen
import ohi.andre.consolelauncher.tuils.LongClickableSpan
import ohi.andre.consolelauncher.tuils.PrivateIOReceiver
import ohi.andre.consolelauncher.tuils.PublicIOReceiver
import ohi.andre.consolelauncher.tuils.Tuils
import ohi.andre.consolelauncher.tuils.stuff.FakeLauncherActivity
import ohi.andre.consolelauncher.tuils.interfaces.Inputable
import ohi.andre.consolelauncher.tuils.interfaces.Outputable
import ohi.andre.consolelauncher.tuils.interfaces.Reloadable
import ohi.andre.consolelauncher.wallpaper.RetuiWallpaperService
import java.io.File
import kotlin.math.max
import android.content.Context
import android.widget.EditText
import android.view.KeyEvent
import android.widget.TextView
import java.util.ArrayList
import java.util.HashSet
import java.util.Set
import ohi.andre.consolelauncher.MainManager
import ohi.andre.consolelauncher.UIManager
import ohi.andre.consolelauncher.managers.settings.LauncherSettings
import ohi.andre.consolelauncher.managers.LauncherSoundManager
import ohi.andre.consolelauncher.managers.KeyboardShortcutManager
import ohi.andre.consolelauncher.managers.apps.AppsManager.LaunchInfo

internal fun shouldReturnToLauncherHome(action: String?, categories: kotlin.collections.Set<String>?): Boolean =
    action == Intent.ACTION_MAIN && categories?.contains(Intent.CATEGORY_HOME) == true

class LauncherActivity : ohi.andre.consolelauncher.localization.LocalizedAppCompatActivity(), Reloadable {
    @get:JvmName("getUIManager")
    var uiManager: UIManager? = null
        private set
    private var main: MainManager? = null

    /** Runs input the way the launcher's own terminal does; used by search opened over other apps. */
    internal fun commandExecuter(): ohi.andre.consolelauncher.tuils.interfaces.CommandExecuter? = main?.executer()

    private var privateIOReceiver: PrivateIOReceiver? = null
    private var publicIOReceiver: PublicIOReceiver? = null

    private var openKeyboardOnStart = false
    private var inputFocusOrientation = Configuration.ORIENTATION_UNDEFINED
    private var rotatedSinceWindowFocus = false
    private var keyboardOpenBeforeRotation = false
    private val pendingReloadMessages = StringBuilder()
    private var canApplyTheme = false
    private var backButtonEnabled = false
    private var breathOutRoot: BreathOutLayout? = null
    private var launcherResumed = false
    private var startupHomeFramePending = false
    private val startupHomeResult = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { }

    private fun requestStartupHomeAfterDraw() {
        if (startupHomeFramePending || !launcherResumed || uiManager == null || StartupMenuManager.isFirstInstallPending(this) || !StartupMenuManager.hasPendingDefaultLauncher(this)) return
        startupHomeFramePending = true
        val root = window.decorView
        root.postOnAnimation {
            startupHomeFramePending = false
            if (!launcherResumed || root !== window.decorView || !root.hasWindowFocus()) return@postOnAnimation
            if (!StartupMenuManager.preparationWindowDismissed()) { requestStartupHomeAfterDraw(); return@postOnAnimation }
            startupHomeFramePending = true
            val launch = Runnable {
                startupHomeFramePending = false
                if (launcherResumed && root === window.decorView && root.hasWindowFocus()) {
                    try { StartupMenuManager.consumeDefaultLauncherRequest(this)?.let { startupHomeResult.launch(it) } }
                    catch (error: Exception) {
                        Tuils.log(error)
                        android.widget.Toast.makeText(this, R.string.startup_default_launcher_unavailable, android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= 29 && root.isHardwareAccelerated) {
                root.viewTreeObserver.registerFrameCommitCallback { root.post(launch) }
                root.invalidate()
            } else root.postOnAnimation { root.post(launch) }
        }
    }


    private var categories: MutableSet<ReloadMessageCategory?>? = null


    private val `in`: Inputable = object : Inputable {
        override fun `in`(s: String?) {
            if (this@LauncherActivity.uiManager != null) {
                uiManager!!.setInput(s)
            }
        }

        override fun changeHint(s: String?) {
            if (this@LauncherActivity.uiManager != null) {
                uiManager!!.setHint(s)
            }
        }

        override fun resetHint() {
            if (this@LauncherActivity.uiManager != null) {
                uiManager!!.setHint(
                    Tuils.getHint(
                        if (main != null) main!!.mainPack.currentDirectory.getAbsolutePath() else Tuils.getFolder()
                            .getAbsolutePath()
                    )
                )
            }
        }
    }

    private val out: Outputable = object : Outputable {
        override fun onOutput(s: CharSequence?, category: Int) {
            if (this@LauncherActivity.uiManager != null) {
                uiManager!!.setOutput(s, category)
            }
        }

        override fun onOutput(color: Int, s: CharSequence?) {
            if (this@LauncherActivity.uiManager != null) {
                uiManager!!.setOutput(color, s)
            }
        }

        override fun onOutput(s: CharSequence?) {
            if (this@LauncherActivity.uiManager != null) {
                uiManager!!.setOutput(s, TerminalManager.CATEGORY_OUTPUT)
            }
        }

        override fun dispose() {}
    }

    public override fun onCreate(savedInstanceState: Bundle?) {
        instance = this
        inputFocusOrientation = resources.configuration.orientation

        // Special check for MANAGE_EXTERNAL_STORAGE (API 30+)
        if (shouldRequestAllFilesAccess()) {
            if (!Environment.isExternalStorageManager()) {
                try {
                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                    intent.addCategory("android.intent.category.DEFAULT")
                    intent.setData(
                        Uri.parse(
                            String.format(
                                "package:%s",
                                getApplicationContext().getPackageName()
                            )
                        )
                    )
                    startActivityForResult(intent, MANAGE_STORAGE_REQUEST)
                } catch (e: Exception) {
                    val intent = Intent()
                    intent.setAction(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    startActivityForResult(intent, MANAGE_STORAGE_REQUEST)
                }
                Toast.makeText(
                    this,
                    getString(R.string.launcher_grant_storage),
                    Toast.LENGTH_LONG
                ).show()
                enableEdgeToEdge()
                super.onCreate(savedInstanceState)
                registerLauncherBackCallback()
                return
            }
        }

        if (!XMLPrefsManager.loadCommons(this)) {
            super.onCreate(savedInstanceState)
            val error = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding(32, 64, 32, 32)
                addView(android.widget.TextView(this@LauncherActivity).apply {
                    text = getString(R.string.settings_load_failed, XMLPrefsManager.lastLoadError.orEmpty())
                })
                addView(android.widget.Button(this@LauncherActivity).apply {
                    setText(R.string.settings_load_retry)
                    setOnClickListener { recreate() }
                })
            }
            setContentView(error)
            return
        }
        refreshFromLoadedPrefs()
        LauncherSettings.freezeLegacyWallpaperAuto(this)
        SpaceManager.ensureInitialized(this)
        // Built-in widgets you have not edited follow the version that ships with this build.
        runCatching { ohi.andre.consolelauncher.managers.lua.BundledWidgets.refreshUnedited(this) }

        // Dot mode is pure black from the first frame: no wallpaper showing through while the launcher starts.
        val dotMode = ohi.andre.consolelauncher.managers.settings.LauncherMode.isDot()
        val useSystemWP = XMLPrefsManager.getBoolean(Ui.system_wallpaper) && !dotMode
        if (useSystemWP) {
            setTheme(R.style.Custom_SystemWP)
        } else {
            setTheme(R.style.Custom_Solid)
        }

        if (dotMode) window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.BLACK))
        requestNoTitleIfFullscreen(this)
        enableEdgeToEdge()

        super.onCreate(savedInstanceState)
        registerLauncherBackCallback()

        overridePendingTransition(0, 0)

        if (isFinishing()) {
            return
        }

        val permissionsToRequest: MutableList<String?> = ArrayList<String?>()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            if (shouldRequestLegacyExternalStoragePermissions()) {
                if (ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.READ_EXTERNAL_STORAGE
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    permissionsToRequest.add(Manifest.permission.READ_EXTERNAL_STORAGE)
                }
                if (ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    permissionsToRequest.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            && XMLPrefsManager.getBoolean(Behavior.tui_notification)
            && !StartupMenuManager.isFirstInstallPending(this)
        ) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (!permissionsToRequest.isEmpty()) {
            ActivityCompat.requestPermissions(
                this,
                permissionsToRequest.toTypedArray<String?>(),
                STARTING_PERMISSION
            )
        } else {
            canApplyTheme = true
            finishOnCreate()
        }
    }

    private fun finishOnCreate() {
        val defaultExceptionHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.currentThread()
            .setUncaughtExceptionHandler(Thread.UncaughtExceptionHandler { thread: Thread?, ex: Throwable? ->
                Tuils.toFile(ex)
                defaultExceptionHandler!!.uncaughtException(thread, ex)
            })

        RegexManager(this@LauncherActivity)
        TimeManager(this)

        val filter = IntentFilter()
        filter.addAction(PrivateIOReceiver.ACTION_INPUT)
        filter.addAction(PrivateIOReceiver.ACTION_OUTPUT)
        filter.addAction(PrivateIOReceiver.ACTION_REPLY)

        privateIOReceiver = PrivateIOReceiver(this, out, `in`)
        LocalBroadcastManager.getInstance(getApplicationContext())
            .registerReceiver(privateIOReceiver!!, filter)

        val filter1 = IntentFilter()
        filter1.addAction(PublicIOReceiver.ACTION_CMD)
        filter1.addAction(PublicIOReceiver.ACTION_OUTPUT)

        publicIOReceiver = PublicIOReceiver()
        ContextCompat.registerReceiver(
            getApplicationContext(),
            publicIOReceiver,
            filter1,
            BuildConfig.APPLICATION_ID + ".permission.RECEIVE_CMD",
            null,
            ContextCompat.RECEIVER_EXPORTED
        )

        backButtonEnabled = XMLPrefsManager.getBoolean(Behavior.back_button_enabled)

        val showNotification = XMLPrefsManager.getBoolean(Behavior.tui_notification)
        val keeperIntent = Intent(this, KeeperService::class.java)
        if (showNotification) {
            var homePath: String?
            try {
                val homeDir = XMLPrefsManager.get(File::class.java, Behavior.home_path)
                homePath = if (homeDir != null) homeDir.getAbsolutePath() else Tuils.getFolder()
                    .getAbsolutePath()
            } catch (e: Exception) {
                homePath = Tuils.getFolder().getAbsolutePath()
            }
            keeperIntent.putExtra(KeeperService.PATH_KEY, homePath)
            startKeeperServiceSafely(keeperIntent)
        } else {
            try {
                stopService(keeperIntent)
            } catch (e: Exception) {
            }
        }

        applyFullscreen(this)

        try {
            NotificationManager.create(this)
        } catch (e: Exception) {
            Tuils.toFile(e)
        }

        val notifications = !StartupMenuManager.isFirstInstallPending(this) && (showTerminal()
                || printToOutput()
                || ModuleManager.NOTIFICATIONS == ModuleManager.getActiveModule(this))
        if (notifications) {
            try {
                val notificationComponent = ComponentName(this, NotificationService::class.java)
                val pm = getPackageManager()
                pm.setComponentEnabledSetting(
                    notificationComponent,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )

                if (!Tuils.hasNotificationAccess(this)) {
                    val i = Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (i.resolveActivity(getPackageManager()) == null) {
                        Toast.makeText(this, R.string.no_notification_access, Toast.LENGTH_LONG)
                            .show()
                    } else {
                        startActivity(i)
                    }
                }

                NotificationService.requestListenerRebind(this)
            } catch (er: NoClassDefFoundError) {
                val intent = Intent(PrivateIOReceiver.ACTION_OUTPUT)
                intent.putExtra(
                    PrivateIOReceiver.TEXT,
                    getString(R.string.output_notification_error) + Tuils.SPACE + er.toString()
                )
            } catch (er: RuntimeException) {
                Tuils.toFile(er)
            }
        }

        LongClickableSpan.longPressVibrateDuration =
            XMLPrefsManager.getInt(Behavior.long_click_vibration_duration)

        openKeyboardOnStart = XMLPrefsManager.getBoolean(Behavior.auto_show_keyboard)
        if (!openKeyboardOnStart) {
            this.getWindow()
                .setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }

        categories = HashSet<ReloadMessageCategory?>()

        // exit's home-chooser briefly enables FakeLauncher; if killed mid-chooser it can stick.
        try {
            packageManager.setComponentEnabledSetting(
                ComponentName(this, FakeLauncherActivity::class.java),
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                PackageManager.DONT_KILL_APP
            )
        } catch (_: Exception) {
        }

        main = MainManager(this)
        attachLauncherUi(null, openStartupMenu = true, playBootSound = true)
        handleKeyboardShortcutIntent(intent)
    }

    fun keyboardShortcutApps(): List<LaunchInfo> {
        val appsManager = main?.mainPack?.appsManager ?: return emptyList()
        return runCatching {
            (appsManager.shownApps() + appsManager.hiddenApps())
                .distinctBy { it.write() }
                .sortedBy { it.publicLabel?.lowercase() }
        }.getOrDefault(emptyList())
    }

    private fun handleKeyboardShortcutIntent(request: Intent?): Boolean {
        if (request?.action != KeyboardShortcutManager.ACTION_RUN) return false
        if (StartupMenuManager.isFirstInstallPending(this)) return true
        val mapping = KeyboardShortcutManager.resolve(
            this,
            request.getStringExtra(KeyboardShortcutManager.EXTRA_TOKEN),
            request.getStringExtra(KeyboardShortcutManager.EXTRA_ID)
        ) ?: return true
        val appsManager = main?.mainPack?.appsManager ?: return true
        appsManager.findLaunchInfo(mapping.appIdentity)?.let { appsManager.open(this, it) }
        return true
    }

    private fun attachLauncherUi(
        terminalState: TerminalManager.State?,
        openStartupMenu: Boolean,
        playBootSound: Boolean
    ) {
        applyWallpaperWindowMode()
        // The renderer must support clearing pixels before its first surface is created.
        // UIManager paints the normal background inside the shared fade boundary.
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(
            if (ohi.andre.consolelauncher.managers.settings.LauncherMode.isDot()) Color.BLACK else Color.TRANSPARENT))
        window.setFormat(android.graphics.PixelFormat.TRANSLUCENT)

        val mainView = BreathOutLayout(this)
        breathOutRoot = mainView
        mainView.id = R.id.mainview
        mainView.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        android.view.LayoutInflater.from(this).inflate(R.layout.base_view, mainView, true)
        setContentView(mainView)

        if (terminalState == null && XMLPrefsManager.getBoolean(Ui.show_restart_message)) {
            val message = intent.getCharSequenceExtra(Reloadable.MESSAGE)
            if (message != null) out.onOutput(
                Tuils.span(message, XMLPrefsManager.getColor(Theme.restart_message_text_color))
            )
        }

        val rootView = findViewById<View?>(R.id.mainview) as ViewGroup

        applySystemBarIconAppearance()

        this@LauncherActivity.uiManager =
            UIManager(this, rootView, main!!.mainPack, canApplyTheme, main!!.executer())
        uiManager!!.scheduleTypefaceRefreshes()
        ohi.andre.consolelauncher.presentation.DualScreen.setDuoSide = { side -> uiManager?.setDuoLayoutMode(side) }
        ohi.andre.consolelauncher.presentation.DualScreen.start(this)
        installWindowInsetsHandler(rootView)

        main!!.setRedirectionListener(uiManager!!.buildRedirectionListener())
        uiManager!!.pack = main!!.mainPack
        uiManager!!.restoreTerminalState(terminalState)
        refreshBreathOutSettings()
        if (playBootSound) LauncherSoundManager.playBoot(this)

        if (terminalState == null) `in`.`in`(Tuils.EMPTYSTRING)
        requestStartupHomeAfterDraw()
        startupMenuRequested = (openStartupMenu || StartupMenuManager.isFirstInstallPending(this)) &&
            StartupMenuManager.maybeOpen(this)
        if (!startupMenuRequested) {
            // Homes that keep the keyboard away until their own gesture: a reload (any setting saved) must not raise it.
            if ((terminalState == null || hasWindowFocus()) && !ohi.andre.consolelauncher.managers.settings.LauncherMode.managesOwnKeyboard()) {
                uiManager!!.activateTerminalInput(openKeyboardOnStart, preserveSelection = terminalState != null)
            }
            restoreGuideSessionAfterReload()
        }
        rootView.post {
            if (launcherResumed && hasWindowFocus()) maybeShowChangelog()
        }
    }

    fun refreshBreathOutSettings() {
        val root = breathOutRoot ?: return
        val enabled = LauncherSettings.getBoolean(Behavior.breath_out)
        applyWallpaperWindowMode()
        root.configure(enabled, LauncherSettings.getInt(Behavior.breath_out_seconds))
        root.setActive(launcherResumed && hasWindowFocus())
    }

    private fun applyWallpaperWindowMode() {
        val dotMode = ohi.andre.consolelauncher.managers.settings.LauncherMode.isDot()
        if (!dotMode && (LauncherSettings.getBoolean(Ui.system_wallpaper) || LauncherSettings.getBoolean(Behavior.breath_out))) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        }
    }

    fun applySettingsAppearance(previous: LauncherSettings.Snapshot, current: LauncherSettings.Snapshot) {
        applyWallpaperWindowMode()
        uiManager?.applyAppearance(previous, current)
    }

    fun refreshUiInPlace() {
        runOnUiThread {
            if (isFinishing || isDestroyed || uiManager == null) return@runOnUiThread
            XMLPrefsManager.dispose()
            if (!XMLPrefsManager.loadCommons(this)) return@runOnUiThread
            val oldManager = uiManager
            val terminalState = oldManager?.snapshotTerminalState()
            oldManager?.preserveSurfaceSessionForReload()
            oldManager?.pause()
            oldManager?.dispose()

            refreshFromLoadedPrefs()
            TimeManager(this)
            Tuils.cancelFont()

            backButtonEnabled = LauncherSettings.getBoolean(Behavior.back_button_enabled)
            openKeyboardOnStart = LauncherSettings.getBoolean(Behavior.auto_show_keyboard)
            window.setSoftInputMode(
                if (openKeyboardOnStart) WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                else WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
            LongClickableSpan.longPressVibrateDuration = LauncherSettings.getInt(Behavior.long_click_vibration_duration)
            applyFullscreen(this)
            attachLauncherUi(terminalState, openStartupMenu = false, playBootSound = false)
            // The new content took the settings page off with the old one: put it back before anything is drawn,
            // so the home never shows bare. The lit part and a status line edited in place are found again once
            // the new home is laid out.
            ohi.andre.consolelauncher.presentation.HomeEditMode.reattach()
            window.decorView.post {
                ohi.andre.consolelauncher.presentation.HomeEditMode.reattach()
                ohi.andre.consolelauncher.presentation.HomeEditPopup.reattach()
            }
            // The rebuilt home has no focus yet; without this it lands on a status row and the keyboard types nowhere.
            // Under the settings page the focus stays with the page.
            if (!ohi.andre.consolelauncher.presentation.HomeEditMode.isOn() &&
                !ohi.andre.consolelauncher.managers.settings.LauncherMode.managesOwnKeyboard()) uiManager?.commandInput?.requestFocus()
        }
    }

    private fun startKeeperServiceSafely(keeperIntent: Intent) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(this, keeperIntent)
            } else {
                startService(keeperIntent)
            }
        } catch (e: RuntimeException) {
            Tuils.toFile(e)
        }
    }

    private fun shouldRequestAllFilesAccess(): Boolean {
        return !this.isPlayStoreBuild && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    }

    private fun shouldRequestLegacyExternalStoragePermissions(): Boolean {
        return !this.isPlayStoreBuild
    }

    private val isPlayStoreBuild: Boolean
        get() = "playstore".equals(BuildConfig.FLAVOR, ignoreCase = true)

    private fun applySystemBarIconAppearance() {
        val lightIcons = XMLPrefsManager.getBoolean(Ui.statusbar_light_icons)
        WindowCompat.getInsetsController(window, window.decorView).run {
            isAppearanceLightStatusBars = !lightIcons
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                isAppearanceLightNavigationBars = !lightIcons
            }
        }
    }

    private fun installWindowInsetsHandler(mainView: View) {
        val originalLeft = mainView.getPaddingLeft()
        val originalTop = mainView.getPaddingTop()
        val originalRight = mainView.getPaddingRight()
        val originalBottom = mainView.getPaddingBottom()

        ViewCompat.setOnApplyWindowInsetsListener(
            mainView,
            OnApplyWindowInsetsListener { view: View?, insets: WindowInsetsCompat? ->
                val safeInsets = insets!!.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
                val imeVisible = insets!!.isVisible(WindowInsetsCompat.Type.ime())
                val imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
                val systemBottom = safeInsets.bottom
                val keyboardOffset = if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q) {
                    legacyImeBottomOffset(mainView, systemBottom)
                } else {
                    max(0, imeBottom - systemBottom)
                }
                CalculatorEngine.rememberImeBottomOffset(this@LauncherActivity, keyboardOffset)
                val effectiveImeVisible = imeVisible || keyboardOffset > 0

                if (this@LauncherActivity.uiManager != null) {
                    uiManager!!.applyWindowInsets(
                        safeInsets.left,
                        safeInsets.top,
                        safeInsets.right,
                        safeInsets.bottom,
                        keyboardOffset,
                        effectiveImeVisible
                    )
                } else {
                    view!!.setPadding(
                        originalLeft + safeInsets.left,
                        originalTop + safeInsets.top,
                        originalRight + safeInsets.right,
                        originalBottom + safeInsets.bottom + keyboardOffset
                    )
                }
                insets
            })
        ViewCompat.requestApplyInsets(mainView)
    }

    private fun legacyImeBottomOffset(mainView: View, systemBottom: Int): Int {
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.Q || mainView.height <= 0) {
            return 0
        }
        val visibleFrame = Rect()
        mainView.getWindowVisibleDisplayFrame(visibleFrame)
        val location = IntArray(2)
        mainView.getLocationOnScreen(location)
        return UIManager.legacyImeBottomOffset(
            location[1] + mainView.height,
            visibleFrame.bottom,
            systemBottom,
            (64f * mainView.resources.displayMetrics.density).toInt()
        )
    }

    private var startupMenuRequested = false
    private var changelogRequested = false

    private fun maybeShowChangelog(): Boolean {
        if (StartupMenuManager.isFirstInstallPending(this) || StartupMenuManager.hasPendingDefaultLauncher(this)) {
            return false
        }
        // Window focus can arrive after the pause that opening the changelog causes. Asking again then would open a
        // second one, and leave changelogRequested set for the return, which would skip resuming the home.
        if (!launcherResumed || startupMenuRequested || StartupMenuManager.isActive(this)) return false
        if (!changelogRequested) changelogRequested = ohi.andre.consolelauncher.managers.ChangelogManager.maybeOpen(this)
        return changelogRequested
    }

    // Touches and keys anywhere on the launcher bring back the idle cursor, which hides after a quiet spell.
    override fun onUserInteraction() {
        super.onUserInteraction()
        ohi.andre.consolelauncher.tuils.OutlineEditText.wakeIdleCursors()
    }

    override fun onResume() {
        super.onResume()
        ohi.andre.consolelauncher.tuils.OutlineEditText.wakeIdleCursors()
        ohi.andre.consolelauncher.presentation.HomeEditMode.onLauncherResumed(this)
        // The sidebar stays away while the settings page is up.
        if (!ohi.andre.consolelauncher.presentation.HomeEditMode.isOn()) ohi.andre.consolelauncher.sidebar.EdgeSidebar.sync(this)
        launcherResumed = true
        // Files edited in other apps while the launcher was away apply now, refreshing only what they changed.
        ohi.andre.consolelauncher.managers.settings.ConfigFileWatcher.start(this)
        ohi.andre.consolelauncher.managers.settings.ConfigFileWatcher.setResumed(true)
        breathOutRoot?.setActive(hasWindowFocus())
        setWallpaperInteractionEnabled(true)
        applyFullscreen(this)
        if (this@LauncherActivity.uiManager != null) {
            if (StartupMenuManager.isFirstInstallPending(this)) {
                if (!startupMenuRequested) startupMenuRequested = StartupMenuManager.maybeOpen(this)
                return
            }
            if (maybeShowChangelog()) return
            uiManager!!.resume()
            requestStartupHomeAfterDraw()
            val guideMessage = GuideManager.consumePendingResumeMessage(this)
            if (!guideMessage.isNullOrEmpty()) {
                uiManager!!.setOutput(guideMessage, TerminalManager.CATEGORY_OUTPUT)
                uiManager!!.refreshSuggestionsSoon()
                uiManager!!.scrollTerminalToEndSoon()
            }
        }
    }

    fun applyOrientationPreference() {
        if (this@LauncherActivity.uiManager != null) {
            uiManager!!.refreshResponsiveLandscapeLayout()
        }
    }

    override fun onStart() {
        super.onStart()
    }

    override fun onRestart() {
        super.onRestart()
    }

    override fun onPause() {
        ohi.andre.consolelauncher.presentation.HomeEditMode.onLauncherPaused(isChangingConfigurations)
        ohi.andre.consolelauncher.managers.settings.ConfigFileWatcher.setResumed(false)
        startupMenuRequested = false
        changelogRequested = false
        launcherResumed = false
        startupHomeFramePending = false
        breathOutRoot?.setActive(false)
        setWallpaperInteractionEnabled(false)
        if (this@LauncherActivity.uiManager != null) {
            uiManager!!.pause()
        }
        super.onPause()
    }

    private var disposed = false

    private fun dispose() {
        if (disposed) return
        disposed = true

        if (main != null) {
            main!!.dispose()
            main!!.destroy()
        }
        if (this@LauncherActivity.uiManager != null) uiManager!!.dispose()
        if (privateIOReceiver != null) LocalBroadcastManager.getInstance(getApplicationContext())
            .unregisterReceiver(privateIOReceiver!!)
        if (publicIOReceiver != null) try {
            unregisterReceiver(publicIOReceiver)
        } catch (e: Exception) {
        }
    }

    override fun onDestroy() {
        ohi.andre.consolelauncher.presentation.DualScreen.stop()
        ohi.andre.consolelauncher.presentation.DualScreen.setDuoSide = null
        dispose()
        if (instance === this) {
            ohi.andre.consolelauncher.managers.settings.ConfigFileWatcher.stop()
            instance = null
        }
        super.onDestroy()
    }

    // Typing belongs to the command line: after Back or a hardware key, focus can sit on a status row or the home
    // pager, where letters and Enter would go nowhere.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && currentFocus !is EditText
            && !ohi.andre.consolelauncher.presentation.HomeEditMode.isOn()
            && (event.keyCode == KeyEvent.KEYCODE_ENTER || event.isPrintingKey)) {
            uiManager?.commandInput?.takeIf { it.isShown }?.requestFocus()
        }
        return super.dispatchKeyEvent(event)
    }

    private fun registerLauncherBackCallback() {
        // Home must consume Back even while its UI is initializing. Android 16
        // routes system Back through this dispatcher, not the legacy overrides.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (breathOutRoot?.wake() == true) return
                // Back closes the settings frame before anything else.
                if (ohi.andre.consolelauncher.presentation.HomeEditMode.isOn()) {
                    ohi.andre.consolelauncher.presentation.HomeEditMode.exit()
                    return
                }
                uiManager?.let { ui ->
                    if (!ui.consumeBackPressed()) ui.onBackPressed()
                }
            }
        })
    }

    override fun reload() {
        uiManager?.preserveSurfaceSessionForReload()
        XMLPrefsManager.dispose()
        invalidate()
        Tuils.cancelFont()
        val intent = Intent(this, LauncherActivity::class.java)
        val message = getIntent().getCharSequenceExtra(Reloadable.MESSAGE)
        val pending = pendingReloadMessages.toString()
        val reloadMessage = when {
            message != null && pending.isNotEmpty() -> message.toString() + Tuils.NEWLINE + pending
            message != null -> message.toString()
            pending.isNotEmpty() -> pending
            else -> null
        }
        if (reloadMessage != null) {
            intent.putExtra(Reloadable.MESSAGE, reloadMessage)
        }
        finish()
        startActivity(intent)
    }

    override fun addMessage(title: String?, message: String?) {
        val formatted = title + ": " + message
        if (pendingReloadMessages.isNotEmpty()) {
            pendingReloadMessages.append(Tuils.NEWLINE)
        }
        pendingReloadMessages.append(formatted)
        if (this@LauncherActivity.uiManager != null) {
            uiManager!!.setOutput(formatted, TerminalManager.CATEGORY_OUTPUT)
        }
    }

    private fun restoreGuideSessionAfterReload() {
        if (!GuideManager.isActive(this) || this@LauncherActivity.uiManager == null) {
            return
        }
        uiManager!!.setOutput(GuideManager.status(this), TerminalManager.CATEGORY_OUTPUT)
        uiManager!!.refreshSuggestionsSoon()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        breathOutRoot?.setActive(launcherResumed && hasFocus)
        setWallpaperInteractionEnabled(hasFocus)
        if (this@LauncherActivity.uiManager != null) {
            uiManager!!.onLauncherWindowFocusChanged(hasFocus)
        }
        if (hasFocus) {
            applyFullscreen(this)
        }
        if (hasFocus) requestStartupHomeAfterDraw()
        if (hasFocus) showPermissionAnswer()
        // Rotating briefly takes the window's focus; getting it back is not the user arriving at the launcher.
        val rotated = hasFocus && rotatedSinceWindowFocus
        if (hasFocus) rotatedSinceWindowFocus = false
        if (hasFocus && this@LauncherActivity.uiManager != null && !StartupMenuManager.isFirstInstallPending(this)) {
            if (maybeShowChangelog()) return
            // These homes keep the keyboard away until their own gesture reveals it.
            if (!ohi.andre.consolelauncher.managers.settings.LauncherMode.managesOwnKeyboard()) uiManager!!.activateTerminalInput(if (rotated) keyboardOpenBeforeRotation else openKeyboardOnStart)
        }
    }

    private fun keyboardOpen(): Boolean =
        ViewCompat.getRootWindowInsets(window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true

    private fun setWallpaperInteractionEnabled(enabled: Boolean) {
        RetuiWallpaperService.setInteraction(this, enabled)
    }

    override fun onCreateContextMenu(menu: ContextMenu?, v: View?, menuInfo: ContextMenuInfo?) {
        super.onCreateContextMenu(menu, v, menuInfo)
    }

    override fun onContextItemSelected(item: MenuItem): Boolean {
        return super.onContextItemSelected(item)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        if (uiManager?.handleAndroidWidgetActivityResult(requestCode, resultCode, data) == true) {
            return
        }

        if (requestCode == TUIXT_REQUEST) {
            if (resultCode == TuixtActivity.SAVE_PRESSED) {
                reload()
            }
        } else if (requestCode == MANAGE_STORAGE_REQUEST) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (Environment.isExternalStorageManager()) {
                    reload()
                } else {
                    Toast.makeText(
                        this,
                        getString(R.string.launcher_storage_required),
                        Toast.LENGTH_LONG
                    ).show()
                    finish()
                }
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == STARTING_PERMISSION) {
            canApplyTheme = true
            finishOnCreate()
        } else if (requestCode == COMMAND_REQUEST_PERMISSION || requestCode == COMMAND_SUGGESTION_REQUEST_PERMISSION || requestCode == LOCATION_REQUEST_PERMISSION) {
            val allowed = if (requestCode == COMMAND_REQUEST_PERMISSION) CommandPermissions.settle(this, permissions, grantResults) else null
            if (allowed ?: (grantResults.size > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED)) {
                reload()
            } else showPermissionAnswer()
        }
    }

    /** Waits until the launcher is back in front and settled: coming back to Home clears the answers it shows. */
    private fun showPermissionAnswer() {
        if (!CommandPermissions.hasAnswer) return
        window.decorView.postDelayed({
            val ui = uiManager
            if (ui == null || isFinishing || !launcherResumed || !hasWindowFocus()) return@postDelayed
            val answer = CommandPermissions.takeAnswer() ?: return@postDelayed
            ui.answerLate(answer.input, answer.text)
            if (answer.dialog != null) TuixtDialog.showConfirm(this, getString(R.string.permission_needed_title), answer.dialog,
                getString(R.string.lock_service_open), getString(R.string.permission_not_now)) { Tuils.openSettingsPage(this, packageName) }
        }, 300L)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        breathOutRoot?.wake()
        setIntent(intent)
        if (handleKeyboardShortcutIntent(intent)) return
        if (shouldReturnToLauncherHome(intent.action, intent.categories)) {
            // Home leaves the settings page, as it leaves any other screen.
            if (ohi.andre.consolelauncher.presentation.HomeEditMode.isOn()) ohi.andre.consolelauncher.presentation.HomeEditMode.exit()
            uiManager?.returnToLauncherHome()
        }
        if (intent.hasExtra(Reloadable.MESSAGE)) {
            reload()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        ohi.andre.consolelauncher.presentation.DualScreen.changed()
        if (launcherResumed && newConfig.orientation != inputFocusOrientation) {
            rotatedSinceWindowFocus = true
            keyboardOpenBeforeRotation = keyboardOpen()
        }
        inputFocusOrientation = newConfig.orientation
        if (this@LauncherActivity.uiManager != null) {
            uiManager!!.onConfigurationChanged(newConfig)
        }
    }

    enum class ReloadMessageCategory {
        THEME,
        BEHAVIOR,
        UI,
        NOTIFICATIONS,
        APPS,
        RSS
    }

    companion object {
        @JvmField
        var instance: LauncherActivity? = null


        @JvmStatic
        fun preview(context: Context) {
            val launcher = instance
            if (launcher != null) {
                launcher.window.decorView.post {
                    if (instance === launcher) launcher.refreshUiInPlace()
                }
                return
            }

            context.startActivity(
                Intent(context, LauncherActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
            )
        }

        @JvmStatic
        fun previewIfRunning(): Boolean {
            val launcher = instance ?: return false
            launcher.window.decorView.post {
                if (instance === launcher) launcher.refreshUiInPlace()
            }
            return true
        }

        const val COMMAND_REQUEST_PERMISSION: Int = 10
        const val STARTING_PERMISSION: Int = 11
        const val COMMAND_SUGGESTION_REQUEST_PERMISSION: Int = 12
        const val LOCATION_REQUEST_PERMISSION: Int = 13

        const val TUIXT_REQUEST: Int = 110
        const val MANAGE_STORAGE_REQUEST: Int = 100
    }
}
