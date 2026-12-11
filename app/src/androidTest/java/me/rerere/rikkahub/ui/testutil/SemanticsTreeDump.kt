package me.rerere.rikkahub.ui.testutil

import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.printToString

/**
 * 超时取证专用：把当前**所有** Compose 根的语义树打出来，且自身永不抛异常。
 *
 * 为什么不能直接用 `compose.onRoot()`：对话框、Popup、BottomSheet 会额外开一个根，
 * 此时 `onRoot()` 的断言是「恰好一个根」，取证代码自己就会抛
 * `Expected exactly '1' node but found '2' nodes that satisfy: (isRoot)`，
 * 把真正的超时信息盖掉（run 48889148232 的 guards 作业踩过）。
 */
internal fun ComposeTestRule.describeSemanticsTrees(maxDepth: Int = 20): String = runCatching {
    val roots = onAllNodes(isRoot(), useUnmergedTree = true)
    val count = roots.fetchSemanticsNodes().size
    (0 until count).joinToString("\n") { index ->
        "root #${index + 1}:\n" + roots[index].printToString(maxDepth = maxDepth)
    }
}.getOrElse { error ->
    "<语义树不可用: ${error.javaClass.simpleName}: ${error.message}>"
}
