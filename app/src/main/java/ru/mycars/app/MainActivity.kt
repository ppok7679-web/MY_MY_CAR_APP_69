package ru.mycars.app

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.Base64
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
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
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
    // Сканы документов: несколько файлов сразу — фото, картинки и PDF
    private val pickDocs = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        fileCallback?.onReceiveValue(if (uris.isNotEmpty()) uris.toTypedArray() else null)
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

        /**
         * PDF → картинки страниц (встроенный в Android PdfRenderer).
         * Возвращает JSON: {"pages":["data:image/jpeg;base64,…"],"total":N} или {"error":"password"|"render"}.
         */
        @JavascriptInterface
        fun pdfToImages(base64: String, maxPages: Int): String {
            val f = File(cacheDir, "scan-" + System.nanoTime() + ".pdf")
            try {
                f.writeBytes(Base64.decode(base64, Base64.DEFAULT))
                val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                try {
                    val pages = JSONArray()
                    val n = minOf(renderer.pageCount, maxOf(1, maxPages))
                    for (i in 0 until n) {
                        val page = renderer.openPage(i)
                        try {
                            // по большей стороне 1600 px — текст читается, а места немного
                            val k = 1600f / maxOf(page.width, page.height)
                            val w = maxOf(1, (page.width * k).toInt())
                            val h = maxOf(1, (page.height * k).toInt())
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val out = ByteArrayOutputStream()
                            bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
                            bmp.recycle()
                            pages.put("data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
                        } finally {
                            page.close()
                        }
                    }
                    return JSONObject().put("pages", pages).put("total", renderer.pageCount).toString()
                } finally {
                    renderer.close()
                    pfd.close()
                }
            } catch (e: SecurityException) {
                return JSONObject().put("error", "password").toString()   // PDF с паролем
            } catch (e: Exception) {
                return JSONObject().put("error", "render").toString()
            } finally {
                f.delete()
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
                    val multiple = params?.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                    when {
                        // сканы документов: фото, картинки и PDF, несколько штук
                        multiple -> pickDocs.launch(arrayOf("image/*", "application/pdf"))
                        // картинка машины: JPG, PNG, WebP и другие
                        accept.contains("image/") -> pickFile.launch("image/*")
                        // файл копии — любой файл (у .json на телефонах разные типы)
                        else -> pickFile.launch("*/*")
                    }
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
