package com.booklistener.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * 项目自绘图标集。
 *
 * 背景：material-icons-extended 依赖包含数千个图标类，R8 release 在 4G cgroup 环境下
 * 处理该输入会 OOM / 极慢。本项目实际只用其中 10 个图标，故将它们的 Material 官方
 * 24x24 path 数据内联为 ImageVector（Apache 2.0，与官方同源），
 * 依赖切换为 material-icons-core（仅含基础图标）。
 *
 * Icon() 默认 tint 覆盖 fill 色，故 fill 统一用 Color.Black 不影响显示。
 */
object AppIcons {

    private fun build(name: String, pathData: String): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = PathParser().parsePathString(pathData).toNodes(),
            fill = SolidColor(Color.Black)
        ).build()

    val MusicNote: ImageVector by lazy {
        build(
            "MusicNote",
            "M12,3v10.55c-0.59,-0.34 -1.27,-0.55 -2,-0.55 -2.21,0 -4,1.79 -4,4" +
                "s1.79,4 4,4 4,-1.79 4,-4V7h4V3h-6z"
        )
    }

    val Cloud: ImageVector by lazy {
        build(
            "Cloud",
            "M19.35,10.04C18.67,6.59 15.64,4 12,4 9.11,4 6.6,5.64 5.35,8.04 " +
                "2.34,8.36 0,10.91 0,14c0,3.31 2.69,6 6,6h13c2.76,0 5,-2.24 5,-5 " +
                "0,-2.64 -2.05,-4.78 -4.65,-4.96z"
        )
    }

    val Folder: ImageVector by lazy {
        build(
            "Folder",
            "M10,4H4C2.9,4 2.01,4.9 2.01,6L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 " +
                "2,-2V8c0,-1.1 -0.9,-2 -2,-2h-8l-2,-2z"
        )
    }

    val Pause: ImageVector by lazy {
        build("Pause", "M6,19h4V5H6v14zM14,5v14h4V5h-4z")
    }

    val SkipNext: ImageVector by lazy {
        build("SkipNext", "M6,18l8.5,-6L6,6v12zM16,6v12h2V6h-2z")
    }

    /**
     * 竖条 + 等腰三角形（顶点水平居中朝左），Material 官方 skip_previous 语义。
     * 注意：官方 path 为 "M6,6h2v12H6zm3.5,6l8.5,6V6z"，其中「z 闭合后紧跟相对移动 m」在
     * 部分旧安卓版本的 path 解析中相对基准出错，导致三角形渲染成直角三角形（顶点被顶到左上角）。
     * 故改写为两个独立子路径 + 纯绝对命令，几何等价（竖条 x6-8、三角顶点 (9.5,12) 等腰），
     * 规避该解析兼容性问题；同时加 UT 断言解析后节点坐标锁定几何。
     */
    val SkipPrevious: ImageVector by lazy {
        build(
            "SkipPrevious",
            "M6,6L8,6L8,18L6,18ZM9.5,12L18,18L18,6Z"
        )
    }

    val Flag: ImageVector by lazy {
        build("Flag", "M14.4,6L14,4H5v17h2v-7h5.6l0.4,2h7V6z")
    }

    val Repeat: ImageVector by lazy {
        build(
            "Repeat",
            "M7,7h10v3l4,-4 -4,-4v3H5v6h2V7zM17,17H7v-3l-4,4 4,4v-3h12v-6h-2v4z"
        )
    }

    val RepeatOne: ImageVector by lazy {
        build(
            "RepeatOne",
            "M7,7h10v3l4,-4 -4,-4v3H5v6h2V7zM17,17H7v-3l-4,4 4,4v-3h12v-6h-2v4z" +
                "M13,15V9h-1L9,10.5V12h1.5v3H13z"
        )
    }

    val Timer: ImageVector by lazy {
        build(
            "Timer",
            "M15,1H9v2h6V1zm-4,13h2V8h-2v6zm8.03,-6.61l1.42,-1.42c-0.43,-0.51 " +
                "-0.9,-0.99 -1.41,-1.41l-1.42,1.42C16.07,4.74 14.12,4 12,4c-4.97,0 " +
                "-9,4.03 -9,9s4.02,9 9,9 9,-4.03 9,-9c0,-2.12 -0.74,-4.07 -1.97,-5.61z" +
                "M12,20c-3.87,0 -7,-3.13 -7,-7s3.13,-7 7,-7 7,3.13 7,7 -3.13,7 -7,7z"
        )
    }

    /** 定时播放（v2.2.26）：Material 官方 "alarm" 24x24 path */
    val Alarm: ImageVector by lazy {
        build(
            "Alarm",
            "M22,5.72l-4.6,-3.86 -0.65,0.76 4.6,3.86L22,5.72zM7.88,3.39L6.6,1.86 2,5.71l1.29,1.53 " +
                "4.59,-3.85zM12.5,8H11v6l4.75,2.85 0.75,-1.23 -4,-2.37V8z" +
                "M12,4c-4.97,0 -9,4.03 -9,9s4.02,9 9,9c4.97,0 9,-4.03 9,-9s-4.03,-9 -9,-9z" +
                "M12,20c-3.87,0 -7,-3.13 -7,-7s3.13,-7 7,-7 7,3.13 7,7 -3.13,7 -7,7z"
        )
    }

    /** 缓存管理：Material 官方 "storage" 24x24 path */
    val Storage: ImageVector by lazy {
        build(
            "Storage",
            "M2,20h20v-4H2V20zM4,17h2v2H4V17zM2,4v4h20V4H2zM4,6h2V4H4V6z" +
                "M2,12h20v-2H2V12zM4,9h2v2H4V9z"
        )
    }

    /** 关于：Material 官方 "info" 24x24 path */
    val Info: ImageVector by lazy {
        build(
            "Info",
            "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2z" +
                "M13,17h-2v-6h2v6zM13,9h-2V7h2v2z"
        )
    }

    /** 毛玻璃特效（外观）：Material 官方 "palette" 24x24 path */
    val Palette: ImageVector by lazy {
        build(
            "Palette",
            "M12,2C6.49,2 2,6.49 2,12s4.49,10 10,10 1.38,0 2.5,-1.12 2.5,-2.5 " +
                "c0,-0.61 -0.23,-1.2 -0.64,-1.67 -0.08,-0.1 -0.13,-0.21 -0.13,-0.33 " +
                "0,-0.28 0.22,-0.5 0.5,-0.5H16c3.31,0 6,-2.69 6,-6 0,-4.96 -4.49,-9 -10,-9z" +
                "M5.5,11.5c-0.83,0 -1.5,-0.67 -1.5,-1.5s0.67,-1.5 1.5,-1.5 1.5,0.67 1.5,1.5 " +
                "-0.67,1.5 -1.5,1.5zM8.5,6.5C7.67,6.5 7,5.83 7,5s0.67,-1.5 1.5,-1.5S10,4.17 " +
                "10,5 9.33,6.5 8.5,6.5zM13.5,6.5c-0.83,0 -1.5,-0.67 -1.5,-1.5s0.67,-1.5 " +
                "1.5,-1.5 1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5zM17.5,11.5c-0.83,0 -1.5,-0.67 " +
                "-1.5,-1.5s0.67,-1.5 1.5,-1.5 1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5z"
        )
    }

    /** 主题-白天（外观模式 LIGHT）：Material 官方 "light_mode" 24x24 path */
    val Sun: ImageVector by lazy {
        build(
            "Sun",
            "M12,7c-2.76,0 -5,2.24 -5,5s2.24,5 5,5 5,-2.24 5,-5 -2.24,-5 -5,-5zM2,13h2c0.55,0 1,-0.45 1,-1s-0.45,-1 -1,-1L2,11c-0.55,0 -1,0.45 -1,1s0.45,1 1,1zM18,13h2c0.55,0 1,-0.45 1,-1s-0.45,-1 -1,-1h-2c-0.55,0 -1,0.45 -1,1s0.45,1 1,1zM11,2v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1L13,2c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1zM11,20v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1v-2c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1zM5.99,4.58c-0.39,-0.39 -1.03,-0.39 -1.41,0 -0.39,0.39 -0.39,1.03 0,1.41l1.06,1.06c0.39,0.39 1.03,0.39 1.41,0s0.39,-1.03 0,-1.41L5.99,4.58zM18.36,16.95c-0.39,-0.39 -1.03,-0.39 -1.41,0 -0.39,0.39 -0.39,1.03 0,1.41l1.06,1.06c0.39,0.39 1.03,0.39 1.41,0s0.39,-1.03 0,-1.41l-1.06,-1.06zM19.42,5.99c0.39,-0.39 0.39,-1.03 0,-1.41 -0.39,-0.39 -1.03,-0.39 -1.41,0l-1.06,1.06c-0.39,0.39 -0.39,1.03 0,1.41s1.03,0.39 1.41,0l1.06,-1.06zM7.05,18.36c0.39,-0.39 0.39,-1.03 0,-1.41 -0.39,-0.39 -1.03,-0.39 -1.41,0l-1.06,1.06c-0.39,0.39 -0.39,1.03 0,1.41s1.03,0.39 1.41,0l1.06,-1.06z"
        )
    }

    /** 主题-黑夜（外观模式 DARK）：Material 官方 "dark_mode" 24x24 path */
    val Moon: ImageVector by lazy {
        build(
            "Moon",
            "M12,3c-4.97,0 -9,4.03 -9,9s4.03,9 9,9 9,-4.03 9,-9c0,-0.46 -0.04,-0.92 -0.1,-1.36 -0.98,1.37 -2.58,2.26 -4.4,2.26 -2.98,0 -5.4,-2.42 -5.4,-5.4 0,-1.81 0.89,-3.42 2.26,-4.4 -0.44,-0.06 -0.9,-0.1 -1.36,-0.1z"
        )
    }

    /** 主题-自动（外观模式 FOLLOW_SYSTEM）：Material 官方 "brightness_auto" 24x24 path */
    val AutoLoop: ImageVector by lazy {
        build(
            "AutoLoop",
            "M10.85,12.65h2.3L12,9l-1.15,3.65zM20,8.69V4h-4.69L12,0.69 8.69,4H4v4.69L0.69,12 4,15.31V20h4.69L12,23.31 15.31,20H20v-4.69L23.31,12 20,8.69zM14.3,16l-0.7,-2h-3.2l-0.7,2H7.8L11,7h2l3.2,9h-1.9z"
        )
    }

    /** v2.0.14 语言（i18n 入口）：Material 官方 "language" 24x24 path */
    val Language: ImageVector by lazy {
        build(
            "Language",
            "M12.87,15.07l-2.54,-2.51 0.03,-0.03c1.74,-1.94 2.98,-4.17 3.71,-6.53L17,6L17,4h-7L10,2L8,2v2L1,4v1.99h11.17C11.5,7.92 10.44,9.75 9,11.35 8.07,10.32 7.3,9.19 6.69,8h-2c0.73,1.63 1.73,3.17 2.98,4.56l-5.09,5.02L4,19l5,-5 2.11,2.11c0.41,-2.02 1.25,-3.91 2.46,-5.6 0.1,0.9 0.03,1.79 -0.19,2.64z " +
                "M18.99,17.05l-1.67,-1.65c-0.27,-0.27 -0.71,-0.27 -0.98,0l-1.67,1.65c-0.27,0.27 -0.27,0.71 0,0.98l1.67,1.65c0.27,0.27 0.71,0.27 0.98,0l1.67,-1.65c0.27,-0.27 0.27,-0.71 0,-0.98z " +
                "M18.32,17.03c0.02,0.34 -0.24,0.6 -0.59,0.6h-0.65c-0.35,0 -0.61,-0.26 -0.59,-0.6 0.02,-0.34 0.24,-0.6 0.59,-0.6h0.65c0.35,0 0.61,0.26 0.59,0.6z"
        )
    }

    /** v2.2.1 系列分组收展：Material 官方 "expand_more" 24x24 path（展开时旋转 180°） */
    val ExpandMore: ImageVector by lazy {
        build("ExpandMore", "M16.59,8.59L12,13.17 7.41,8.59 6,10l6,6 6,-6z")
    }
}
