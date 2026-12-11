package ru.mycars.app

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.CalendarContract
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Приложение «Мои машины».
 * Весь интерфейс — в app/src/main/assets/index.html, здесь он открывается на весь экран.
 * Данные хранятся на телефоне (localStorage внутри приложения), интернет не нужен.
 */
class MainActivity : ComponentActivity() {

    private lateinit var web: WebView
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    // Выбор файла: картинка PNG для кнопки с камерой или файл резервной копии
    private val pickFile = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        fileCallback?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
        fileCallback = null
    }

    // Сохранение резервной копии: системное окно «Сохранить как» с выбором папки
    private var pendingBackup: String? = null
    private val saveBackupDoc = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val json = pendingBackup
        pendingBackup = null
        val result = when {
            uri == null || json == null -> "null"          // пользователь отменил
            else -> try {
                contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                "true"
            } catch (e: Exception) { "false" }
        }
        web.evaluateJavascript("window.onBackupSaved && window.onBackupSaved($result)", null)
    }

    /** Методы, которые вызывает страница приложения: window.AndroidApp.… */
    inner class Bridge {
        @JavascriptInterface
        fun saveBackup(json: String, fileName: String) {
            runOnUiThread {
                pendingBackup = json
                saveBackupDoc.launch(fileName)
            }
        }

        /** Открывает календарь телефона с готовым событием на весь день date (ГГГГ-ММ-ДД). */
        @JavascriptInterface
        fun addToCalendar(title: String, description: String, date: String) {
            runOnUiThread {
                try {
                    val day = LocalDate.parse(date)
                    // События «на весь день» календарь хранит в UTC
                    val begin = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                    val end = day.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                    val intent = Intent(Intent.ACTION_INSERT)
                        .setData(CalendarContract.Events.CONTENT_URI)
                        .putExtra(CalendarContract.Events.TITLE, title)
                        .putExtra(CalendarContract.Events.DESCRIPTION, description)
                        .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
                        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
                    startActivity(intent)
                } catch (e: ActivityNotFoundException) {
                    web.evaluateJavascript("window.onCalendarFail && window.onCalendarFail()", null)
                } catch (e: Exception) {
                    web.evaluateJavascript("window.onCalendarFail && window.onCalendarFail()", null)
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        web = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#121212"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true      // чтобы машины сохранялись
            settings.allowFileAccess = true
            webViewClient = WebViewClient()
            addJavascriptInterface(Bridge(), "AndroidApp")
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    view: WebView?,
                    callback: ValueCallback<Array<Uri>>?,
                    params: FileChooserParams?
                ): Boolean {
                    fileCallback?.onReceiveValue(null)
                    fileCallback = callback
                    val accept = params?.acceptTypes?.joinToString(",").orEmpty()
                    // Для картинки — только PNG; для копии — любой файл (у .json на телефонах разные типы)
                    pickFile.launch(if (accept.contains("png")) "image/png" else "*/*")
                    return true
                }
            }
        }
        // WebView кладём в контейнер: отступы ставятся контейнеру, а не WebView —
        // у самого WebView отступы не сдвигают страницу, и шапка уходила под строку уведомлений.
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#121212"))
            addView(web, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        setContentView(root)

        // Рисуем под системными панелями сами и отступаем ровно на их высоту
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, root).apply {
            isAppearanceLightStatusBars = false      // светлые значки на тёмном фоне
            isAppearanceLightNavigationBars = false
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or
                WindowInsetsCompat.Type.ime()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        // Кнопка «Назад»: закрыть окно / вернуться в основное меню / выйти
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript("window.appBack ? window.appBack() : false") { result ->
                    if (result != "true") finish()
                }
            }
        })

        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else web.loadUrl("file:///android_asset/index.html")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }
}
