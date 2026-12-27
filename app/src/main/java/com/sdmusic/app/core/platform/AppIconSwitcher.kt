package com.sdmusic.app.core.platform

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.sdmusic.app.data.model.AppIconStyle

/**
 * Switches the Android launcher icon by enabling the selected `<activity-alias>`
 * and disabling all other aliases with [PackageManager.DONT_KILL_APP].
 */
object AppIconSwitcher {
    private const val ALIAS_LIQUID_GLASS = "com.sdmusic.app.MainActivityAliasLiquidGlass"
    private const val ALIAS_CLASSIC_DARK = "com.sdmusic.app.MainActivityAliasClassicDark"
    private const val ALIAS_INDIGO_GLOW = "com.sdmusic.app.MainActivityAliasIndigoGlow"

    private val aliasMap: Map<AppIconStyle, String> = mapOf(
        AppIconStyle.LIQUID_GLASS to ALIAS_LIQUID_GLASS,
        AppIconStyle.CLASSIC_DARK to ALIAS_CLASSIC_DARK,
        AppIconStyle.INDIGO_GLOW to ALIAS_INDIGO_GLOW
    )

    fun aliasNameFor(style: AppIconStyle): String =
        aliasMap[style] ?: ALIAS_LIQUID_GLASS

    fun apply(context: Context, style: AppIconStyle) {
        val pm = context.packageManager
        val pkg = context.packageName
        val targetAlias = aliasNameFor(style)

        // Enable target first so a launcher entry always exists during the swap.
        runCatching {
            val targetComponent = ComponentName(pkg, targetAlias)
            val currentState = pm.getComponentEnabledSetting(targetComponent)
            if (currentState != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                pm.setComponentEnabledSetting(
                    targetComponent,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        }

        aliasMap.values.forEach { alias ->
            if (alias == targetAlias) return@forEach
            runCatching {
                val component = ComponentName(pkg, alias)
                val currentState = pm.getComponentEnabledSetting(component)
                if (currentState != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                    pm.setComponentEnabledSetting(
                        component,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                    )
                }
            }
        }
    }
}
