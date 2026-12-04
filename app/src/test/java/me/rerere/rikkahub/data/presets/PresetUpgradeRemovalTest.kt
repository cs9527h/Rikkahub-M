package me.rerere.rikkahub.data.presets

import me.rerere.rikkahub.data.datastore.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 升级/重装不得复活用户删过的预制项（E 组要求 2）。
 *
 * 场景：老版本留下的状态里 `removed = true`，新版本 catalog 里这一项版本号涨了，同时还新增了别的条目。
 * 预期：新增条目照常安装；删过的那一项**保持 removed、版本号不被改写、也不会进安装队列**
 * （文件写回发生在 `skillsToInstall` 里，队列里没有它就是不会写回磁盘）。再跑一次（模拟重启）仍然如此。
 */
class PresetUpgradeRemovalTest {

    private fun skill(id: String, name: String, version: Int = 1) = PresetDefinition(
        id = id,
        kind = PresetKind.SKILL,
        name = name,
        description = "d",
        skillName = name,
        version = version,
    )

    @Test
    fun `removed preset is not resurrected by a catalog upgrade that adds items`() {
        val catalog = PresetCatalog(
            version = 2,
            items = listOf(
                // 老项升级：用户删过，不能因为版本号变了就装回来
                skill("skill.weread", "weread", version = 2),
                // 新项：应当正常安装
                skill("skill.new", "new"),
            ),
        )
        val before = Settings(
            presetExtensions = listOf(
                PresetExtensionState(id = "skill.weread", removed = true, installedVersion = 1),
            ),
        )

        val plan = computeInstallPlan(catalog, before, existingSkills = emptySet())

        assertEquals("只允许安装新增项", listOf("skill.new"), plan.skillsToInstall.map { it.id })
        val weread = plan.nextStates.first { it.id == "skill.weread" }
        assertTrue("删过的项升级后必须还是 removed", weread.removed)
        assertEquals("removed 项的版本号不能被升级逻辑改写", 1, weread.installedVersion)
        assertTrue(
            "安装队列里没有它，文件就不会被写回磁盘",
            plan.skillsToInstall.none { it.id == "skill.weread" },
        )

        // 重启一次：新状态再走一遍计划，仍然什么都不装（文件已在盘上、删过的仍删过）
        val restart = computeInstallPlan(catalog, before.copy(presetExtensions = plan.nextStates), setOf("new"))
        assertTrue("重启后不能再出现待安装项", restart.skillsToInstall.isEmpty())
        assertTrue("重启后 removed 仍要保持", restart.nextStates.first { it.id == "skill.weread" }.removed)
    }

    @Test
    fun `restore is the only path that clears removed`() {
        val catalog = PresetCatalog(items = listOf(skill("skill.weread", "weread")))
        val removed = PresetExtensionState(id = "skill.weread", removed = true, installedVersion = 1)

        // 用户显式恢复：只有这里会清 removed，并重新进安装队列
        val restored = removed.copy(removed = false, disabled = false)
        val plan = computeInstallPlan(catalog, Settings(presetExtensions = listOf(restored)), emptySet())
        assertEquals(listOf("skill.weread"), plan.skillsToInstall.map { it.id })
        assertTrue(plan.nextStates.single().removed.not())
    }
}
