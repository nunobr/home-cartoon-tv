package org.jellyfin.androidtv.homecartoon

import android.app.Activity
import android.app.AlertDialog
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Ficheiro partilhado pelas apps Home Cartoon: procura e instala versões novas a partir do GitHub. */
class HomeCartoonFileProvider : FileProvider()

object HomeCartoonUpdater {
	@Volatile private var checkedThisSession = false
	@Volatile private var busy = false

	/** Procura uma vez por sessão, sem mostrar nada se não houver novidades. */
	fun checkOnStart(activity: Activity, versionUrl: String) {
		if (checkedThisSession) return
		checkedThisSession = true
		check(activity, versionUrl, silent = true)
	}

	fun findActivity(context: android.content.Context): Activity? {
		var c: android.content.Context? = context
		while (c is ContextWrapper) {
			if (c is Activity) return c
			c = c.baseContext
		}
		return null
	}

	fun check(activity: Activity, versionUrl: String, silent: Boolean) {
		if (busy) return
		busy = true
		if (!silent) toast(activity, "A procurar atualizações…")
		Thread {
			val result = runCatching { JSONObject(httpGetText(versionUrl)) }
			activity.runOnUiThread {
				busy = false
				if (activity.isFinishing) return@runOnUiThread
				val json = result.getOrNull()
				if (json == null) {
					if (!silent) toast(activity, "Não foi possível procurar atualizações.")
					return@runOnUiThread
				}
				val remoteCode = json.optLong("versionCode", 0)
				val remoteName = json.optString("versionName", "")
				val apkUrl = json.optString("apk", "")
				if (remoteCode > currentVersionCode(activity) && apkUrl.isNotEmpty()) {
					AlertDialog.Builder(activity)
						.setTitle("Nova versão da Home Cartoon")
						.setMessage("Há uma versão nova ($remoteName). Queres atualizar agora?")
						.setPositiveButton("Atualizar") { _, _ -> startUpdate(activity, apkUrl) }
						.setNegativeButton("Agora não", null)
						.show()
				} else if (!silent) {
					toast(activity, "A Home Cartoon está atualizada.")
				}
			}
		}.start()
	}

	private fun startUpdate(activity: Activity, apkUrl: String) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) {
			AlertDialog.Builder(activity)
				.setTitle("Autorizar instalação")
				.setMessage("Para se atualizar sozinha, a Home Cartoon precisa de autorização para instalar apps. Ativa a opção no ecrã seguinte, volta atrás e carrega outra vez em Atualizar.")
				.setPositiveButton("Continuar") { _, _ ->
					runCatching {
						activity.startActivity(
							Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + activity.packageName))
						)
					}.onFailure { toast(activity, "Ativa \"Instalar apps desconhecidas\" para a Home Cartoon nas Definições.") }
				}
				.setNegativeButton("Cancelar", null)
				.show()
			return
		}

		val progress = AlertDialog.Builder(activity)
			.setTitle("A atualizar a Home Cartoon")
			.setMessage("A descarregar… 0%")
			.setCancelable(false)
			.show()

		Thread {
			val result = runCatching {
				val dir = File(activity.cacheDir, "updates").apply { mkdirs() }
				val file = File(dir, "home-cartoon.apk")
				download(apkUrl, file) { pct ->
					activity.runOnUiThread { progress.setMessage("A descarregar… $pct%") }
				}
				file
			}
			activity.runOnUiThread {
				runCatching { progress.dismiss() }
				result.fold(
					onSuccess = { install(activity, it) },
					onFailure = { toast(activity, "A transferência falhou. Tenta outra vez.") },
				)
			}
		}.start()
	}

	private fun install(activity: Activity, file: File) {
		val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
			FileProvider.getUriForFile(activity, activity.packageName + ".hcupdate", file)
		} else {
			Uri.fromFile(file)
		}
		val intent = Intent(Intent.ACTION_VIEW).apply {
			setDataAndType(uri, "application/vnd.android.package-archive")
			addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
		}
		runCatching { activity.startActivity(intent) }
			.onFailure { toast(activity, "Não foi possível abrir o instalador.") }
	}

	@Suppress("DEPRECATION")
	private fun currentVersionCode(activity: Activity): Long {
		val info = activity.packageManager.getPackageInfo(activity.packageName, 0)
		return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
	}

	private fun open(url: String): HttpURLConnection {
		var current = URL(url)
		repeat(6) {
			val c = current.openConnection() as HttpURLConnection
			c.instanceFollowRedirects = false
			c.connectTimeout = 15000
			c.readTimeout = 30000
			c.setRequestProperty("User-Agent", "HomeCartoon-Updater")
			val code = c.responseCode
			if (code in 300..399) {
				val location = c.getHeaderField("Location") ?: error("Redirecionamento sem destino")
				current = URL(current, location)
				c.disconnect()
			} else if (code in 200..299) {
				return c
			} else {
				c.disconnect()
				error("HTTP $code")
			}
		}
		error("Demasiados redirecionamentos")
	}

	private fun httpGetText(url: String): String {
		val sep = if (url.contains('?')) '&' else '?'
		val c = open(url + sep + "t=" + System.currentTimeMillis())
		return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
	}

	private fun download(url: String, target: File, onProgress: (Int) -> Unit) {
		val c = open(url)
		val total = c.contentLengthLong
		var done = 0L
		var last = -1
		c.inputStream.use { input ->
			target.outputStream().use { output ->
				val buf = ByteArray(64 * 1024)
				while (true) {
					val n = input.read(buf)
					if (n < 0) break
					output.write(buf, 0, n)
					done += n
					if (total > 0) {
						val pct = (done * 100 / total).toInt()
						if (pct != last) { last = pct; onProgress(pct) }
					}
				}
			}
		}
		if (total > 0 && done != total) error("Transferência incompleta")
	}

	private fun toast(activity: Activity, msg: String) =
		Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
}
