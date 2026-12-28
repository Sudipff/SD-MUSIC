package com.sdmusic.app.core.platform

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ShortcutManager
import android.os.Build
import com.sdmusic.app.data.model.AppIconStyle

/**
 * Switches the Android launcher icon by keeping exactly one `<activity-alias>`
 * enabled at a time and cleaning up stale/duplicate launcher shortcuts.
 */
object AppIconSwitcher {
    private const val DEFAULT_PACKAGE_NAME = "com.sdmusic.app"
    private const val SIMPLE_LIQUID_GLASS = "MainActivityAliasLiquidGlass"
    private const val SIMPLE_CLASSIC_DARK = "MainActivityAliasClassicDark"
    private const val SIMPLE_INDIGO_GLOW = "MainActivityAliasIndigoGlow"

    private val simpleAliasMap: Map<AppIconStyle, String> = mapOf(
        AppIconStyle.LIQUID_GLASS to SIMPLE_LIQUID_GLASS,
        AppIconStyle.CLASSIC_DARK to SIMPLE_CLASSIC_DARK,
        AppIconStyle.INDIGO_GLOW to SIMPLE_INDIGO_GLOW
    )

    fun aliasNameFor(
        style: AppIconStyle,
        packageName: String = DEFAULT_PACKAGE_NAME
    ): String {
        val simpleName = simpleAliasMap[style] ?: SIMPLE_LIQUID_GLASS
        return "$packageName.$simpleName"
    }

    fun componentNameFor(context: Context, style: AppIconStyle): ComponentName {
        val pkg = context.packageName
        val simpleName = simpleAliasMap[style] ?: SIMPLE_LIQUID_GLASS
        val pm = context.packageManager
        val pkgQualified = ComponentName(pkg, "$pkg.$simpleName")
        if (pkg == DEFAULT_PACKAGE_NAME) return pkgQualified
        val hasPkgQualified = runCatching {
            @Suppress("DEPRECATION")
            pm.getActivityInfo(pkgQualified, PackageManager.MATCH_DISABLED_COMPONENTS)
        }.isSuccess
        return if (hasPkgQualified) {
            pkgQualified
        } else {
            val baseQualified = ComponentName(pkg, "$DEFAULT_PACKAGE_NAME.$simpleName")
            val hasBaseQualified = runCatching {
                @Suppress("DEPRECATION")
                pm.getActivityInfo(baseQualified, PackageManager.MATCH_DISABLED_COMPONENTS)
            }.isSuccess
            if (hasBaseQualified) baseQualified else pkgQualified
        }
    }

    fun isStyleActive(context: Context, style: AppIconStyle): Boolean {
        val pm = context.packageManager
        return AppIconStyle.entries.all { candidate ->
            val component = componentNameFor(context, candidate)
            val state = runCatching { pm.getComponentEnabledSetting(component) }.getOrNull()
                ?: return@all false
            if (candidate == style) {
                state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                    (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && candidate == AppIconStyle.LIQUID_GLASS)
            } else {
                state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                    (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && candidate != AppIconStyle.LIQUID_GLASS)
            }
        }
    }

    fun apply(context: Context, style: AppIconStyle): Boolean {
        val pm = context.packageManager
        val targetComponent = componentNameFor(context, style)
        val otherComponents = AppIconStyle.entries
            .filter { it != style }
            .map { componentNameFor(context, it) }

        val targetAlreadyEnabled = runCatching {
            pm.getComponentEnabledSetting(targetComponent) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }.getOrDefault(false)
        val othersAlreadyDisabled = otherComponents.all { component ->
            runCatching {
                pm.getComponentEnabledSetting(component) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }.getOrDefault(false)
        }

        if (targetAlreadyEnabled && othersAlreadyDisabled) {
            cleanupDuplicateOrStaleShortcuts(context, targetComponent, otherComponents)
            return false
        }

        // Disable inactive aliases BEFORE enabling the target alias so launchers
        // never observe two MAIN/LAUNCHER entries enabled simultaneously and
        // create duplicate shortcuts on the home screen or app drawer.
        otherComponents.forEach { component ->
            runCatching {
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

        runCatching {
            val currentState = pm.getComponentEnabledSetting(targetComponent)
            if (currentState != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                pm.setComponentEnabledSetting(
                    targetComponent,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        }

        cleanupDuplicateOrStaleShortcuts(context, targetComponent, otherComponents)
        return true
    }

    private fun cleanupDuplicateOrStaleShortcuts(
        context: Context,
        targetComponent: ComponentName,
        inactiveComponents: List<ComponentName>
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return
        val shortcutManager = runCatching {
            context.getSystemService(ShortcutManager::class.java)
        }.getOrNull() ?: return

        val inactiveClassNames = inactiveComponents.mapTo(HashSet()) { it.className }

        runCatching {
            val dynamicToRemove = shortcutManager.dynamicShortcuts
                .filter { shortcut ->
                    val cls = shortcut.intent?.component?.className
                    cls != null && cls in inactiveClassNames
                }
                .map { it.id }
            if (dynamicToRemove.isNotEmpty()) {
                shortcutManager.removeDynamicShortcuts(dynamicToRemove)
            }
        }

        runCatching {
            val pinned = shortcutManager.pinnedShortcuts
            if (pinned.isEmpty()) return@runCatching
            val idsToDisable = mutableListOf<String>()
            var keptActiveTargetShortcut = false
            for (shortcut in pinned) {
                val cls = shortcut.intent?.component?.className ?: continue
                if (cls in inactiveClassNames) {
                    if (shortcut.isEnabled) {
                        idsToDisable.add(shortcut.id)
                    }
                } else if (cls == targetComponent.className && shortcut.isEnabled) {
                    if (keptActiveTargetShortcut) {
                        idsToDisable.add(shortcut.id)
                    } else {
                        keptActiveTargetShortcut = true
                    }
                }
            }
            if (idsToDisable.isNotEmpty()) {
                shortcutManager.disableShortcuts(idsToDisable, "App icon updated")
            }
        }
    }
}
