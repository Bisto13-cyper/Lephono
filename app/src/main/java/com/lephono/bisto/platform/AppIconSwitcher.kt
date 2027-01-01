package com.lephono.bisto.platform

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.lephono.bisto.core.AppIconVariants

/**
 * App Icon Variants switching (1.9.28 item 36).
 *
 * The launcher entry is an activity-alias (see core/AppIconVariants
 * and the manifest snippet in the integration notes): enabling one
 * alias and disabling the rest changes the home-screen icon and
 * nothing else. MainActivity itself is never disabled, so explicit
 * intents to it (widgets, notifications, the dialer role) keep
 * working whichever icon is chosen.
 *
 * DONT_KILL_APP avoids restarting the app mid-switch; the launcher
 * may still take a moment to redraw, and some launchers move the
 * shortcut to a new position when its component changes — the UI
 * says so instead of promising the icon stays exactly where it was.
 *
 * The PackageManager state is the source of truth; a prefs mirror
 * exists only so backup can carry the choice ([exportValue] /
 * [importValue], Themes section). Wipe: the mirror prefs file is
 * cleared wholesale by the app-data wipe, but the alias state is
 * system state — after a wipe the chosen icon stays until changed
 * here or the app is reinstalled. That is stated, not hidden.
 */
object AppIconSwitcher {

    private const val PREFS = "lephono_app_icon"
    private const val KEY_CHOSEN = "chosen"

    private fun prefs(context: Context) =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun component(
        context: Context,
        variant: AppIconVariants.Variant
    ): ComponentName = ComponentName(
        context.packageName,
        AppIconVariants.componentClassName(variant)
    )

    /** The variant whose alias is currently the launcher entry. */
    fun currentId(context: Context): String {
        val pm = context.packageManager
        val states = AppIconVariants.ALL.associate { variant ->
            variant.id to try {
                pm.getComponentEnabledSetting(component(context, variant))
            } catch (t: Throwable) {
                AppIconVariants.STATE_DEFAULT
            }
        }
        return AppIconVariants.currentId(states)
    }

    /**
     * Make [variantId] the launcher icon. The target alias is
     * enabled before the others are disabled, so there is never a
     * moment with no launcher entry. Result carries the real
     * failure reason for an unknown id or PackageManager failure (icon unchanged as far as the
     * enable step got; re-picking the current icon repairs state).
     */
    /** Outcome of a switch; [error] carries the real failure reason. */
    data class SwitchResult(val ok: Boolean, val error: String? = null)

    fun switchTo(context: Context, variantId: String): SwitchResult {
        val target = AppIconVariants.byId(variantId)
            ?: return SwitchResult(false, "unknown icon id: $variantId")
        val app = context.applicationContext
        val pm = app.packageManager
        return try {
            pm.setComponentEnabledSetting(
                component(app, target),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            for (variant in AppIconVariants.ALL) {
                if (variant.id == target.id) continue
                pm.setComponentEnabledSetting(
                    component(app, variant),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
            prefs(app).edit().putString(KEY_CHOSEN, target.id).apply()
            SwitchResult(true)
        } catch (t: Throwable) {
            // Never swallow: the UI shows this verbatim so the owner
            // can see (and report) the actual reason, e.g.
            // "IllegalArgumentException: Unknown component ...".
            SwitchResult(
                false,
                t.javaClass.simpleName + ": " + (t.message ?: "no detail")
            )
        }
    }

    /** Backup export: the chosen variant id. */
    fun exportValue(context: Context): String = currentId(context)

    /** Backup import: apply the backed-up choice. */
    fun importValue(context: Context, variantId: String?): Boolean {
        if (AppIconVariants.byId(variantId) == null) return false
        return switchTo(context, variantId!!).ok
    }

    fun clearMirror(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
