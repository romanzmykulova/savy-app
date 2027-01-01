package im.savy.app.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The signs of the app, one hand: lines of one width on a field of 24, round at their ends. */
object Signs {
    private fun line(name: String, path: String, /** Filled, not an outline. */ solid: Boolean = false) = lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(addPathNodes(path), fill = if (solid) SolidColor(Color.Black) else null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()
    }
    val back by line("back", "M20 12H4.5M11 5.5L4.5 12L11 18.5")
    val choose by line("choose", "M7 10L12 15L17 10")
    val add by line("add", "M12 5V19M5 12H19")
    val send by line("send", "M12 19V5.5M5.8 11.7L12 5.5L18.2 11.7")
    val down by line("down", "M12 5V18.5M5.8 12.3L12 18.5L18.2 12.3")
    val reply by line("reply", "M9.5 5.5L4.5 10.5L9.5 15.5M4.5 10.5H13.5A6 6 0 0 1 19.5 16.5V18.5")
    val smile by line("smile", "M12 3.500A8.500 8.500 0 1 1 11.990 3.500ZM8.300 14C9.200 15.500 10.500 16.200 12 16.200C13.500 16.200 14.800 15.500 15.700 14M9.200 9.500V10.100M14.800 9.500V10.100")
    val off by line("off", "M6.5 6.5L17.5 17.5M17.5 6.5L6.5 17.5")
    val bell by line("bell", "M6 10A6 6 0 0 1 18 10C18 14.2 19.3 15.8 20 17H4C4.700 15.800 6 14.200 6 10ZM10 20.200A2.200 2.200 0 0 0 14 20.200")
    val silent by line("silent", "M8.300 5.300A6 6 0 0 1 18 10C18 11.500 18.200 12.700 18.500 13.700M16.500 17H4C4.700 15.800 6 14.200 6 10C6 9.300 6.100 8.700 6.300 8.100M10 20.200A2.200 2.200 0 0 0 14 20.200M4 4L20 20")
    val waits by line("waits", "M12 3.500A8.500 8.500 0 1 1 11.990 3.500ZM12 7.500V12L15 14")
    val file by line("file", "M7.500 3.500H13.500L18.500 8.500V18.500A2 2 0 0 1 16.500 20.500H7.500A2 2 0 0 1 5.500 18.500V5.500A2 2 0 0 1 7.500 3.500ZM13.500 3.500V8.500H18.500")
    val picture by line("picture", "M5.500 4.500H18.500A2 2 0 0 1 20.500 6.500V17.500A2 2 0 0 1 18.500 19.500H5.500A2 2 0 0 1 3.500 17.500V6.500A2 2 0 0 1 5.500 4.500ZM4 17L9 12L13 16L15.800 13.300L20 17M15.500 8.600A.6 .6 0 1 1 15.490 8.600Z")
    val camera by line("camera", "M8.500 6.500L10 4.500H14L15.500 6.500H18.500A2 2 0 0 1 20.500 8.500V17A2 2 0 0 1 18.500 19H5.500A2 2 0 0 1 3.500 17V8.500A2 2 0 0 1 5.500 6.500ZM12 9.200A3.300 3.300 0 1 1 11.990 9.200Z")
    val copy by line("copy", "M10.500 8.500H17.500A2 2 0 0 1 19.500 10.500V18A2 2 0 0 1 17.500 20H10.500A2 2 0 0 1 8.500 18V10.500A2 2 0 0 1 10.500 8.500ZM5 15.300A2 2 0 0 1 4.500 14V6A2 2 0 0 1 6.500 4H14A2 2 0 0 1 15.300 4.700")
    val leave by line("leave", "M13.500 4.500H7.500A2 2 0 0 0 5.500 6.500V17.500A2 2 0 0 0 7.500 19.500H13.500M10.500 12H20M16.500 8.500L20 12L16.500 15.500")
    val alone by line("alone", "M12 18A.7 .7 0 1 1 11.990 18ZM8.800 15.300A4.800 4.800 0 0 1 14 14.400M5.300 11.700A9.800 9.800 0 0 1 9.500 9.200M13.500 8.900A9.800 9.800 0 0 1 18.700 11.700M4.500 4.500L19.500 19.500")
    val edit by line("edit", "M5 19L5.900 15.300L15.700 5.500A1.900 1.900 0 0 1 18.500 8.300L8.700 18.100ZM14 7.200L16.800 10")
    val task by line("task", "M8 5.500H6.500A1.500 1.500 0 0 0 5 7V18.500A1.500 1.500 0 0 0 6.500 20H17.500A1.500 1.500 0 0 0 19 18.500V7A1.500 1.500 0 0 0 17.500 5.500H16M9.500 3.800H14.500V7H9.500ZM9 13.500L11.200 15.700L15 11.500")
    val pin by line("pin", "M9 4.500H15M9.800 4.500V10L7 13.500H17L14.200 10V4.500M12 13.500V20")
    val mark by line("mark", "M7.500 4.500H16.500A1 1 0 0 1 17.500 5.500V19.500L12 15.500L6.500 19.500V5.500A1 1 0 0 1 7.500 4.500Z")
    val unread by line("unread", "M12 5A7 7 0 1 1 11.990 5ZM12 10.500A1.500 1.500 0 1 1 11.990 10.500Z")
    val link by line("link", "M10 14A3.700 3.700 0 0 0 15.200 14L18.200 11A3.700 3.700 0 0 0 13 5.800L12 6.800M14 10A3.700 3.700 0 0 0 8.800 10L5.800 13A3.700 3.700 0 0 0 11 18.200L12 17.200")
    val bin by line("bin", "M5 7H19M9.500 7V4.500H14.500V7M6.800 7L7.600 19.500H16.400L17.200 7M10.200 10.500V16M13.800 10.500V16")
    val search by line("search", "M10.500 4.500A6 6 0 1 1 10.490 4.500ZM15 15L19.500 19.500")
    val spark by line("spark", "M11 4.500L12.700 9.300L17.500 11L12.700 12.700L11 17.500L9.300 12.700L4.500 11L9.300 9.300ZM18 15.500V19.500M16 17.500H20")
    val on by line("on", "M9.500 6L15.500 12L9.500 18")
    val stop by line("stop", "M8 7H16A1 1 0 0 1 17 8V16A1 1 0 0 1 16 17H8A1 1 0 0 1 7 16V8A1 1 0 0 1 8 7Z", solid = true)
    val microphone by line("microphone", "M12 3.500A2.800 2.800 0 0 1 14.800 6.300V11.500A2.800 2.800 0 0 1 9.200 11.500V6.300A2.800 2.800 0 0 1 12 3.500ZM6 11.500A6 6 0 0 0 18 11.500M12 17.500V20.500M9 20.500H15")
    val asks by line("asks", "M9 9.300A3 3 0 1 1 13.200 12C12.300 12.500 12 13.100 12 14.200M12 17.600V17.700")
    val repeat by line("repeat", "M5 11V10A3.500 3.500 0 0 1 8.500 6.500H18.500M15.500 3.500L18.500 6.500L15.500 9.500M19 13V14A3.500 3.500 0 0 1 15.500 17.500H5.500M8.500 14.500L5.500 17.500L8.500 20.500")
    val loud by line("loud", "M4.500 9.500V14.500H8L12.500 18.500V5.500L8 9.500ZM15.500 9A4 4 0 0 1 15.500 15M17.800 6.500A7.500 7.500 0 0 1 17.800 17.500")
    val ear by line("ear", "M6.500 4.500H9.500L11 8.500L9 10A10 10 0 0 0 14 15L15.500 13L19.500 14.500V17.500A2 2 0 0 1 17.500 19.500A13.500 13.500 0 0 1 4.500 6.500A2 2 0 0 1 6.500 4.500Z")
    val hang by line("hang", "M3.500 13.500C8 8.800 16 8.800 20.500 13.500L18.300 16.500L14.700 15V12.400C12.900 12 11.100 12 9.300 12.400V15L5.700 16.500Z")
    val wire by line("wire", "M5 15V12A7 7 0 0 1 19 12V15M5 14H7.500V19H6.500A1.500 1.500 0 0 1 5 17.500ZM19 14H16.500V19H17.500A1.500 1.500 0 0 0 19 17.500Z")
    val blue by line("blue", "M7.500 8L16.500 16L12 20V4L16.500 8L7.500 16")
    val muted by line("muted", "M9.200 9V11.500A2.800 2.800 0 0 0 13.500 13.900M14.800 11.500V6.300A2.800 2.800 0 0 0 9.500 5M6.500 11.500A5.500 5.500 0 0 0 15.500 15.700M17.500 11.500A5.500 5.500 0 0 1 17.200 13.300M12 17V20M4.500 4.500L19.500 19.500")
    val keys by line("keys", "M5 7H19A1.500 1.500 0 0 1 20.500 8.500V15.500A1.500 1.500 0 0 1 19 17H5A1.500 1.500 0 0 1 3.500 15.500V8.500A1.500 1.500 0 0 1 5 7ZM7 10.500H7.100M10.300 10.500H10.400M13.600 10.500H13.700M16.900 10.500H17M8.500 14H15.500")
    val wave by line("wave", "M5 10.500V13.500M8.500 8V16M12 5.500V18.500M15.500 8V16M19 10.500V13.500")
    val people by line("people", "M9 11.500A3.300 3.300 0 1 1 9.010 11.500ZM3.500 19C3.500 15.800 6 14 9 14S14.500 15.800 14.500 19M15.500 5.200A3.300 3.300 0 0 1 15.500 11.200M17 14.300C19.200 14.900 20.500 16.600 20.500 19")
    val folder by line("folder", "M4 7.500A1.500 1.500 0 0 1 5.500 6H9.500L11.500 8H18.500A1.500 1.500 0 0 1 20 9.500V17A1.500 1.500 0 0 1 18.500 18.500H5.500A1.500 1.500 0 0 1 4 17Z")
    val archive by line("archive", "M4.500 5.500H19.500V9H4.500ZM6 9V18.500H18V9M10 12.500H14")
    val talk by line("talk", "M7 5H17A3 3 0 0 1 20 8V13A3 3 0 0 1 17 16H12L7.500 19.500V16H7A3 3 0 0 1 4 13V8A3 3 0 0 1 7 5Z")
    val here by line("here", "M5 12.500L10 17.500L19 7.500")

    /** Savy's own mark, for where no organization is yet. */
    val savy by lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder("savy", 55.dp, 43.5.dp, 54.96665f, 43.46f)
            .addPath(addPathNodes("m13.483327 0h28q6 0 9.570 4.820l1.670 2.250Q57.483327 13.500 52.143327 19.460l-18.320 20.460q-6.340 7.080 -12.680 0L2.8233269 19.460q-5.340 -5.960 -0.580 -12.390l1.670 -2.250Q7.4833269 0 13.483327 0Z"), fill = SolidColor(Color(0xFF0A70F5)))
            .addPath(addPathNodes("m36.483327 10.423022c-2.400 -3.600 -7.400 -4.600 -11.400 -3.600 -4.700 1.200 -6.400 5.700 -3.800 8.600 2.200 2.500 7.400 3 10.800 4.600 4.400 2 4.800 7 0.900 9.500 -3.900 2.500 -11.100 1.600 -14.500 -2.700"), stroke = SolidColor(Color.White), strokeLineWidth = 5.6f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()
    }
}

/** A sign says nothing to a screen reader: the control around it does. */
@Composable
fun Sign(sign: ImageVector, size: Dp = 24.dp, tint: Color = LocalContentColor.current, modifier: Modifier = Modifier) = Icon(sign, null, modifier.size(size), tint)
