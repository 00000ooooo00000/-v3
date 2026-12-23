package app.vp

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.WindowManager
import android.widget.*
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.ui.PlayerView
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import android.app.Dialog
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var player: ExoPlayer
    private lateinit var input: EditText
    private lateinit var status: TextView
    private var updated = false
    private lateinit var thumb: ImageView
    private lateinit var playButton: Button
    private lateinit var downButton: Button
    private val cookie by lazy { File(filesDir, "x.txt") }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true }
        input = EditText(this).apply { hint = "영상 링크"; setSingleLine() }
        status = TextView(this)
        player = ExoPlayer.Builder(this).build()
        box.addView(input)
        fun button(t: String, f: () -> Unit) = box.addView(Button(this).apply { text = t; setOnClickListener { f() } })
        button("확인") { task(::check) }
        thumb = ImageView(this).apply { visibility = View.GONE }
        box.addView(thumb, LinearLayout.LayoutParams(-1, 500))
        button("▶ 바로 재생") { task(::play) }
        playButton = box.getChildAt(box.childCount - 1) as Button
        button("⬇ 최고화질 다운로드") { task(::download) }
        downButton = box.getChildAt(box.childCount - 1) as Button
        button("X 로그인") { login() }
        button("X 로그아웃") {
            CookieManager.getInstance().removeAllCookies(null); cookie.delete(); say("로그아웃했습니다") }
        ready(false)
        input.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(e: Editable?) { ready(false); thumb.visibility = View.GONE }
            override fun beforeTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) {}
            override fun onTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) {}
        })
        button("추출 엔진 업데이트") { task(needLink = false) {
            YoutubeDL.getInstance().updateYoutubeDL(this, YoutubeDL.UpdateChannel.STABLE); say("업데이트 완료") } }
        box.addView(status)
        box.addView(PlayerView(this).also { it.player = player }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(box)
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let { input.setText(Regex("https?://\\S+").find(it)?.value ?: it) }
    }

    private fun say(t: String) = runOnUiThread { status.text = t }

    private fun task(f: (String) -> Unit) = task(true, f)
    private fun task(needLink: Boolean, f: (String) -> Unit) {
        val link = input.text.toString().trim()
        if (needLink && !link.startsWith("http")) { say("링크를 확인해주세요"); return }
        say("처리 중... (처음에는 오래 걸립니다)")
        thread {
            try {
                YoutubeDL.getInstance().init(applicationContext)
                FFmpeg.getInstance().init(applicationContext)
                if (!updated) {
                    updated = true
                    try { YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.STABLE) }
                    catch (e: Exception) { }
                }
                f(link)
            } catch (e: Exception) { say("실패: ${e.message?.takeLast(300)}") }
        }
    }

    private fun isTweet(link: String) = "twitter.com/" in link || "x.com/" in link

    private fun <T> withFallback(link: String, block: (String?) -> T): T =
        try { block(null) } catch (e: Exception) {
            if (!isTweet(link)) throw e
            try { block("twitter:api=syndication") } catch (second: Exception) { throw e }
        }

    private fun request(link: String, api: String?) = YoutubeDLRequest(link).apply {
        addOption("--no-playlist")
        if (isTweet(link)) addOption("--playlist-items", "1")
        if (isTweet(link) && cookie.exists()) addOption("--cookies", cookie.absolutePath)
        if (api != null) addOption("--extractor-args", api)
    }

    private fun directUrls(link: String, sort: String) = withFallback(link) { api ->
        val r = request(link, api)
        r.addOption("-g"); r.addOption("-S", sort)
        r.addOption("-f", if (isTweet(link)) "b[protocol=https]/bv*+ba/b" else "bv*+ba/b")
        YoutubeDL.getInstance().execute(r).out.lines().filter { it.startsWith("http") }
    }

    private fun ready(on: Boolean) { playButton.isEnabled = on; downButton.isEnabled = on }

    private fun check(link: String) {
        val lines = withFallback(link) { api ->
            val r = request(link, api)
            r.addOption("-f", if (isTweet(link)) "b[protocol=https]/bv*+ba/b" else "bv*+ba/b")
            r.addOption("--print", "thumbnail"); r.addOption("--print", "urls")
            YoutubeDL.getInstance().execute(r).out.lines().filter { it.isNotBlank() }
        }
        val image = try {
            if (lines[0].startsWith("http")) java.net.URL(lines[0]).openStream().use { BitmapFactory.decodeStream(it) }
            else MediaMetadataRetriever().run { setDataSource(lines[1], emptyMap()); frameAtTime.also { release() } }
        } catch (e: Exception) { null }
        runOnUiThread {
            if (input.text.toString().trim() == link) {
                thumb.setImageBitmap(image); thumb.visibility = if (image == null) View.GONE else View.VISIBLE
                ready(true); status.text = "연결 확인 완료"
            }
        }
    }

    private fun login() {
        val web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        val dialog = Dialog(this, android.R.style.Theme_Material_Light_NoActionBar)
        fun save() {
            val all = CookieManager.getInstance().getCookie("https://x.com") ?: return
            if ("auth_token=" !in all) return
            cookie.writeText("# Netscape HTTP Cookie File\n" + all.split("; ").joinToString("") {
                ".x.com\tTRUE\t/\tTRUE\t2147483647\t${it.substringBefore('=')}\t${it.substringAfter('=')}\n" })
            say("로그인 완료"); dialog.dismiss()
        }
        web.webViewClient = object : WebViewClient() {
            override fun doUpdateVisitedHistory(v: WebView?, u: String?, reload: Boolean) { save() }
        }
        dialog.setContentView(web); dialog.show()
        web.loadUrl("https://x.com/i/flow/login")
    }

    private fun play(link: String) {
        val urls = directUrls(link, "res:1080,vcodec:h264,acodec:aac")
        runOnUiThread {
            val factory = DefaultMediaSourceFactory(this)
            val s = urls.map { factory.createMediaSource(MediaItem.fromUri(it)) }
            thumb.visibility = View.GONE
            player.setMediaSource(if (s.size > 1) MergingMediaSource(s[0], s[1]) else s[0])
            player.prepare(); player.play(); status.text = "재생 중"
        }
    }

    private fun download(link: String) {
        val dir = File(cacheDir, "dl").apply { deleteRecursively(); mkdirs() }
        withFallback(link) { api ->
            val r = request(link, api)
            r.addOption("-f", if (isTweet(link)) "b[protocol=https]/bv*+ba/b" else "bv*+ba/b")
            r.addOption("--merge-output-format", "mkv")
            r.addOption("-o", "${dir.absolutePath}/%(title).50B [%(id)s].%(ext)s")
            YoutubeDL.getInstance().execute(r, null) { p, _, _ -> say("받는 중 ${p.toInt().coerceAtLeast(0)}%") }
        }
        dir.listFiles()?.forEach { file ->
            val v = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
            contentResolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
            file.delete()
        }
        say("다운로드 폴더에 저장했습니다")
    }

    override fun onStop() { super.onStop(); player.pause() }
    override fun onDestroy() { super.onDestroy(); player.release() }
}
