package io.github.lixidong.apiradar.plugin

import com.intellij.DynamicBundle
import org.jetbrains.annotations.PropertyKey

private const val BUNDLE = "messages.ApiRadarBundle"

/**
 * 插件 UI 文案。跟随 IDE 语言：中文语言包下自动使用 ApiRadarBundle_zh_CN.properties。
 */
object ApiRadarBundle : DynamicBundle(BUNDLE) {

    @JvmStatic
    fun message(@PropertyKey(resourceBundle = BUNDLE) key: String, vararg params: Any): String =
        getMessage(key, *params)
}
