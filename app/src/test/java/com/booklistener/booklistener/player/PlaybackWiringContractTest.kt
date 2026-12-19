package com.booklistener.player

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 接线契约测试（v2.2.36）。
 *
 * 为什么需要这一层：本项目反复出现同一类 bug —— 纯函数/单测都对，但**没人调用**。
 * 例：循环模式字段与设置页都正确，只有 MediaPlayService 启动时没读设置；
 * 虚拟轨 reattach 写了两个重载，只改了一个；完成标记的 init 写在了 VM 却漏在服务里。
 * 这类"漏调用"在纯逻辑测试里恒真，只能对着调用点断言。
 *
 * 断言对象是**去掉注释后的源码**，因此注释里提到某个名字不算通过。
 */
class PlaybackWiringContractTest {

    private fun source(relative: String): String {
        var root: File? = File(System.getProperty("user.dir")).absoluteFile
        while (root != null && !File(root, "app/src/main/java").isDirectory) root = root.parentFile
        requireNotNull(root) { "找不到仓库根目录" }
        val file = File(root, "app/src/main/java/com/booklistener/booklistener/$relative")
        assertTrue("源码不存在: ${file.path}", file.isFile)
        return stripComments(file.readText())
    }

    private fun stripComments(text: String): String =
        text.replace(Regex("""/\*[\s\S]*?\*/"""), "")
            .replace(Regex("""(?m)^\s*//.*$"""), "")
            .replace(Regex("""//[^\n"]*$""", RegexOption.MULTILINE), "")

    @Test
    fun serviceBootstrapsPlayerThroughSettingsEntry() {
        val onCreate = source("player/MediaPlayService.kt")
        assertTrue(
            "MediaPlayService 必须用 attachFromSettings 起播放器：直接 attach 会丢掉持久化循环模式，" +
                "表现就是设置页显示列表、播完却停",
            onCreate.contains("PlaybackController.attachFromSettings(")
        )
        assertTrue(
            "不得在服务里绕过唯一入口重新拼装 attach + restore",
            !onCreate.contains("PlaybackController.attach(player)")
        )
    }

    @Test
    fun serviceInitializesCompletionStoreForColdStart() {
        assertTrue(
            "冷启动到点播放没有 Activity，完成标记必须在服务里 init",
            source("player/MediaPlayService.kt").contains("PlaybackCompletionStore.init(this)")
        )
    }

    @Test
    fun nextAndPreviousGoThroughRepeatNavigation() {
        val controller = source("player/PlaybackController.kt")
        assertTrue(
            "队尾/队首导航必须走 RepeatNavigation，交给 Player.next() 在 OFF 下是 no-op",
            controller.contains("RepeatNavigation.nextIndex(") &&
                controller.contains("RepeatNavigation.previousIndex(")
        )
        assertTrue(
            "不得退回直接调用播放器的 next()/previous()",
            !controller.contains("player?.next()") && !controller.contains("player?.previous()")
        )
    }

    @Test
    fun virtualTrackReattachHappensInEveryResolvePath() {
        val vm = source("ui/PlayerViewModel.kt")
        val launcher = source("player/PlaybackLauncher.kt")
        assertTrue(
            "解析会把 #track_ 标记丢掉，VM 的解析入口必须 reattach",
            vm.contains("VirtualTrackUri.reattach(")
        )
        assertTrue(
            "定时播放走 PlaybackLauncher 的另一条解析路径，同样必须 reattach",
            launcher.contains("VirtualTrackUri.reattach(")
        )
    }

    @Test
    fun scheduledStartHappensOnMainDispatcher() {
        val launcher = source("player/PlaybackLauncher.kt")
        assertTrue(
            "ExoPlayer 只允许 application 线程访问，定时起播必须在 Main 上",
            launcher.contains("Dispatchers.Main")
        )
    }
}
