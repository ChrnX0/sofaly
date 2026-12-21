package br.paulo.tvlauncher.telas

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.database.Cursor
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Looper
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowApplicationPackageManager
import org.robolectric.shadows.ShadowContentResolver
import java.util.concurrent.ConcurrentHashMap

/**
 * Chamadas que na TV atravessam o binder até o system_server (ou leem o APK de outro app) feitas na thread da tela
 * (caça de esperas, 09/12/2026). O Robolectric responde na hora; na TV cada uma custa de ~1 ms a dezenas de ms e a thread
 * da tela fica parada esperando. Só anota: os shadows abaixo chamam o original e registram quem pediu (1º quadro do
 * nosso código na pilha). Ligado só nos testes que pedem `@Config(shadows = [...])`.
 */
object BinderVigia {
    @Volatile var ligado = false
    val vistas = ConcurrentHashMap<String, Int>()

    fun anota(oque: String) {
        if (!ligado || !Looper.getMainLooper().isCurrentThread) return
        val nosso = Thread.currentThread().stackTrace.firstOrNull {
            it.className.startsWith("br.paulo.tvlauncher") && !it.className.startsWith("br.paulo.tvlauncher.telas.")
        } ?: return
        val k = "$oque <- ${nosso.className.substringAfterLast('.')}.${nosso.methodName}:${nosso.lineNumber}"
        vistas.merge(k, 1, Int::plus)
    }

    fun colher(): Map<String, Int> = HashMap(vistas).also { vistas.clear() }
}

@Implements(className = "android.app.ApplicationPackageManager", isInAndroidSdk = false)
class BinderVigiaPm : ShadowApplicationPackageManager() {
    @Implementation override fun queryIntentActivities(intent: Intent, flags: Int): List<ResolveInfo> {
        BinderVigia.anota("queryIntentActivities"); return super.queryIntentActivities(intent, flags)
    }
    @Implementation override fun queryIntentServices(intent: Intent, flags: Int): List<ResolveInfo> {
        BinderVigia.anota("queryIntentServices"); return super.queryIntentServices(intent, flags)
    }
    @Implementation override fun queryIntentContentProviders(intent: Intent, flags: Int): List<ResolveInfo> {
        BinderVigia.anota("queryIntentContentProviders"); return super.queryIntentContentProviders(intent, flags)
    }
    @Implementation override fun queryBroadcastReceivers(intent: Intent, flags: Int): List<ResolveInfo> {
        BinderVigia.anota("queryBroadcastReceivers"); return super.queryBroadcastReceivers(intent, flags)
    }
    @Implementation override fun resolveActivity(intent: Intent, flags: Int): ResolveInfo? {
        BinderVigia.anota("resolveActivity"); return super.resolveActivity(intent, flags)
    }
    @Implementation override fun getLaunchIntentForPackage(p: String): Intent? {
        BinderVigia.anota("getLaunchIntentForPackage"); return super.getLaunchIntentForPackage(p)
    }
    @Implementation override fun getLeanbackLaunchIntentForPackage(p: String): Intent? {
        BinderVigia.anota("getLeanbackLaunchIntentForPackage"); return super.getLeanbackLaunchIntentForPackage(p)
    }
    @Implementation override fun getInstalledPackages(flags: Int): List<PackageInfo> {
        BinderVigia.anota("getInstalledPackages"); return super.getInstalledPackages(flags)
    }
    @Implementation override fun getInstalledApplications(flags: Int): List<ApplicationInfo> {
        BinderVigia.anota("getInstalledApplications"); return super.getInstalledApplications(flags)
    }
    @Implementation override fun getPackageInfo(p: String, flags: Int): PackageInfo? {
        BinderVigia.anota("getPackageInfo"); return super.getPackageInfo(p, flags)
    }
    @Implementation override fun getApplicationInfo(p: String, flags: Int): ApplicationInfo? {
        BinderVigia.anota("getApplicationInfo"); return super.getApplicationInfo(p, flags)
    }
    @Implementation override fun getComponentEnabledSetting(c: ComponentName): Int {
        BinderVigia.anota("getComponentEnabledSetting"); return super.getComponentEnabledSetting(c)
    }
    @Implementation override fun getApplicationEnabledSetting(p: String): Int {
        BinderVigia.anota("getApplicationEnabledSetting"); return super.getApplicationEnabledSetting(p)
    }
    @Implementation override fun getApplicationIcon(p: String): Drawable? {
        BinderVigia.anota("getApplicationIcon (lê o APK do app)"); return super.getApplicationIcon(p)
    }
    @Implementation override fun getActivityIcon(c: ComponentName): Drawable? {
        BinderVigia.anota("getActivityIcon (lê o APK do app)"); return super.getActivityIcon(c)
    }
}

@Implements(android.content.ContentResolver::class)
class BinderVigiaCr : ShadowContentResolver() {
    @Implementation override fun query(uri: Uri, proj: Array<String>?, sel: String?, args: Array<String>?, ordem: String?): Cursor? {
        BinderVigia.anota("ContentResolver.query ${uri.authority}"); return super.query(uri, proj, sel, args, ordem)
    }
    @Implementation override fun call(uri: Uri, metodo: String, arg: String?, extras: android.os.Bundle?): android.os.Bundle? {
        BinderVigia.anota("ContentResolver.call ${uri.authority} $metodo"); return super.call(uri, metodo, arg, extras)
    }
}
