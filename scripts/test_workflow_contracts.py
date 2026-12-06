"""Repository-specific safety wiring checks; actionlint validates YAML/Actions syntax separately."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parent.parent
RELEASE = (ROOT / ".github/workflows/release.yml").read_text()
CI = (ROOT / ".github/workflows/ci-build.yml").read_text() if (ROOT / ".github/workflows/ci-build.yml").exists() else (ROOT / ".github/workflows/daily-build.yml").read_text()


def job(workflow, name):
    match = re.search(r"(?ms)^  " + re.escape(name) + r":\n(.*?)(?=^  [a-z][a-z0-9_-]*:\n|\Z)", workflow)
    if not match:
        raise AssertionError("Missing job: " + name)
    return match[1]


class WorkflowContractsTest(unittest.TestCase):
    def test_only_the_release_workflow_publishes_releases(self):
        workflows = list((ROOT / ".github/workflows").glob("*.yml"))
        names = {path.name for path in workflows}
        # 历史 nightly / 预览 / 一次性迁移工作流已移除，避免与正式发布链重复
        self.assertNotIn("mate-v1-preview.yml", names)
        self.assertNotIn("promote-043-stable.yml", names)
        publishers = [path.name for path in workflows if "gh release create" in path.read_text() or "softprops/action-gh-release" in path.read_text()]
        self.assertEqual(["release.yml"], publishers)
        # 日常检查只编译和测试，不产出安装包
        self.assertNotIn("assembleGithubRelease", CI)
        self.assertIn(":app:assembleGithubDebug", CI)

    def test_publish_requires_successful_build_and_upgrade(self):
        publish = job(RELEASE, "publish")
        needs = re.search(r"^    needs: \[([^]]+)\]$", publish, re.M)
        self.assertIsNotNone(needs)
        self.assertEqual({"build", "upgrade"}, {value.strip() for value in needs[1].split(",")})
        self.assertNotIn("continue-on-error:", RELEASE)
        self.assertIn('[ "$BUILD_RESULT" = success ]', publish)
        self.assertIn('[ "$UPGRADE_RESULT" = success ]', publish)
        self.assertIn("steps.gate.outputs.publish == 'true'", publish)
        self.assertIn("github.ref == 'refs/heads/master'", publish)
        self.assertIn('[ "$EVENT_NAME" = workflow_dispatch ]', publish)
        self.assertIn('[ "$REF" = refs/heads/master ]', publish)
        # job 级表达式不再直接决定发布；发布由 gate 步骤统一求值，避免整 job 被 skipped
        self.assertNotIn("inputs.publish_release", publish)

    def test_candidate_build_may_skip_emulator_but_can_never_publish(self):
        """内部测试候选允许跳过模拟器，但跳过模拟器后必须不可能发布正式版。"""
        self.assertIn("skip_instrumented", RELEASE)
        self.assertIn("Skip emulator verification to build an internal test candidate", RELEASE)
        emulator_step = RELEASE.split("- uses: reactivecircus/android-emulator-runner@v2", 1)[1][:400]
        self.assertIn("if: ${{ inputs.skip_instrumented != true }}", emulator_step)
        upgrade = job(RELEASE, "upgrade")
        self.assertIn("inputs.skip_instrumented != true", upgrade)
        # 发布链依赖 upgrade 成功，而 upgrade 被同一开关关掉 -> 跳过模拟器的候选永远发不了版
        publish = job(RELEASE, "publish")
        self.assertIn('[ "$UPGRADE_RESULT" = success ]', publish)
        self.assertIn("steps.gate.outputs.publish == 'true'", publish)
        self.assertNotIn("inputs.publish_release", publish)

    def test_release_push_runs_skip_when_the_commit_is_already_superseded(self):
        """过期的主线提交不该再花 30 分钟签名构建（47127435358 排队 18 分钟后已过期）。"""
        preflight = job(RELEASE, "preflight")
        self.assertIn("github.event_name == 'push'", preflight)
        self.assertIn("refs/heads/master", preflight)
        self.assertIn("ls-remote", preflight)
        build = job(RELEASE, "build")
        self.assertIn("needs: preflight", build)
        self.assertIn("needs.preflight.outputs.superseded != 'true'", build)
        # tag push 与手动 dispatch 是主动动作，不能因为这条 guard 被跳过。
        self.assertNotIn("refs/tags", preflight)

    def test_release_gate_runs_are_deduped_per_commit(self):
        """同一 SHA 曾经在一分钟内起过三次发布门禁（45563124007/45563129372/45563130984），
        每次 30 分钟签名构建 + 全量模拟器；push 与 tag 重复触发必须折成一次。"""
        match = re.search(r"(?ms)^concurrency:\n(.*?)(?=^[a-z])", RELEASE)
        self.assertIsNotNone(match, "release workflow must declare concurrency")
        block = match.group(1)
        self.assertIn("group: release-${{ github.sha }}", block)
        self.assertIn("cancel-in-progress: false", block)

    def test_upgrade_verification_only_runs_where_it_can_gate_publication(self):
        """升级截图只服务于 publish；push 触发的日常完整集成跑不到 publish，
        再起第二台模拟器是纯浪费（实测 2.2~2.7 分钟/次）。"""
        upgrade = job(RELEASE, "upgrade")
        self.assertIn("github.event_name == 'workflow_dispatch'", upgrade)
        # 门禁本身不能因此放松：publish 仍然要求 build 与 upgrade 都成功。
        publish = job(RELEASE, "publish")
        self.assertIn('[ "$UPGRADE_RESULT" = success ]', publish)

    def test_stable_release_uses_automated_gates_and_keeps_pinned_source(self):
        publish = job(RELEASE, "publish")
        # 正式版门禁是可复现的自动化检查（build + upgrade + Lint + 签名/校验和），
        # 不再要求实体设备验收 JSON；但也不允许为此伪造任何验收记录。
        self.assertNotIn("verify_release_acceptance.py", publish)
        self.assertIn("gh release create", publish)
        self.assertIn("sha256sum -c SHA256SUMS.txt", publish)
        self.assertIn("fetch-depth: 0", publish)
        self.assertIn('--target "$GITHUB_SHA"', publish)
        self.assertIn('flags+=(--prerelease)', publish)
        self.assertIn('"${flags[@]}"', publish)
        self.assertNotIn("gh release upload", publish)

    def test_release_version_matches_android_source_and_increases_past_old_preview(self):
        source = (ROOT / "app/build.gradle.kts").read_text()
        version = re.search(r'versionName = "([^"]+)"', source)[1]
        code = int(re.search(r'versionCode = (\d+)', source)[1])
        self.assertIn("VERSION: '" + version + "'", RELEASE)
        self.assertGreater(code, 15)
        self.assertIn('manifest version-code "$apk")" -gt ' + str(code - 1), RELEASE)
        self.assertIn('"$cert" = "$EXPECTED_CERT_SHA256"', RELEASE)
        self.assertIn('"$pkg" = "com.rikkahub.mate"', RELEASE)
        self.assertIn('"${#apks[@]}" -eq 1', RELEASE)

    def test_full_instrumentation_static_analysis_and_failure_reports_are_wired(self):
        for workflow in (RELEASE,):
            self.assertIn(":app:lintGithubDebug", workflow)
            self.assertIn("script: bash scripts/run-connected-verification.sh", workflow)
            wrapper = (ROOT / "scripts/run-connected-verification.sh").read_text()
            self.assertIn(":app:connectedGithubDebugAndroidTest", wrapper)
            app_test_commands = [line for line in wrapper.splitlines() if ":app:connectedGithubDebugAndroidTest" in line]
            for command in app_test_commands:
                self.assertNotIn("testInstrumentationRunnerArguments.class=", command)
            self.assertIn("app/build/outputs/androidTest-results/**", workflow)
            self.assertIn("app/build/test-results/**", workflow)
            self.assertIn("app/schemas/**", workflow)
            self.assertIn("if: always()", workflow)
        self.assertNotIn("continue-on-error:", CI)

    def test_audit_regressions_and_mapping_are_release_gates(self):
        build = job(RELEASE, "build")
        publish = job(RELEASE, "publish")
        self.assertIn("testDebugUnitTest :app:testGithubDebugUnitTest", build)
        self.assertIn("pnpm run test", build)
        self.assertIn("pnpm run typecheck", build)
        self.assertIn("pnpm exec oxlint app", build)
        self.assertIn("*/build/test-results/**", build)
        self.assertIn('--require-marker "Workspace root deletion is prohibited"', build)
        self.assertIn('--require-marker "EPUB total content too large"', build)
        self.assertIn('--require-marker "设置助手"', build)
        self.assertIn('--require-marker "目标位置未提供可写入的数据流"', build)
        self.assertIn('--require-marker "Avatar directory is not local"', build)
        self.assertIn('--require-marker "Backup asset changed during snapshot"', build)
        self.assertIn("test -s app/build/outputs/mapping/githubRelease/mapping.txt", build)
        self.assertIn('zip -j "dist/mapping-${VERSION}.zip"', build)
        self.assertIn("dist/mapping-*.zip", build)
        self.assertIn("dist/mapping-*.zip", publish)
        self.assertIn('--pattern "mapping-${VERSION}.zip"', publish)

    def test_signed_upgrade_uses_release_package_artifacts_and_data_contract(self):
        script = (ROOT / "scripts/compare-installed-screens.sh").read_text()
        self.assertIn("signed) candidate_dir=dist; candidate_package=com.rikkahub.mate", script)
        self.assertIn("python3 scripts/upgrade_data_contract.py prepare", script)
        self.assertIn('python3 scripts/upgrade_data_contract.py verify --version-code "$expected_code"', script)
        self.assertIn('capture "$candidate_package" candidate', script)
        self.assertNotIn('capture com.rikkahub.mate.debug candidate', script)
        self.assertIn('ERROR: $label($theme) window not confirmed', script)
        self.assertNotIn('WARN: $label($theme) window not confirmed', script)

    def test_workflow_secrets_are_environment_values_not_interpolated_shell(self):
        # CI 日常检查不再接触签名密钥；只有正式发布工作流需要这条约束
        for workflow in (RELEASE,):
            self.assertIn('"$STORE_PASSWORD"', workflow)
            self.assertNotIn('echo "storePassword=${{', workflow)
            self.assertNotIn('echo "keyPassword=${{', workflow)


    def test_every_screen_has_a_navigation_entry(self):
        """Every `data object X : Screen` must be registered with entry<Screen.X> in RouteActivity."""
        import pathlib, re
        source = pathlib.Path("app/src/main/java/me/rerere/rikkahub/RouteActivity.kt").read_text(encoding="utf-8")
        defined = set(re.findall(r"data object ([A-Za-z0-9_]+) : Screen", source))
        registered = set(re.findall(r"entry<Screen\.([A-Za-z0-9_]+)>", source))
        missing = sorted(defined - registered)
        self.assertEqual(missing, [], "screens missing navigation entry: " + ", ".join(missing))

    def test_upgrade_verification_reads_version_code_from_gradle(self):
        """升级校验必须按真实 versionCode 校验，不能写死某个版本的数字。"""
        import pathlib
        source = pathlib.Path("scripts/compare-installed-screens.sh").read_text(encoding="utf-8")
        self.assertRegex(source, r"versionCode", "脚本必须从 app/build.gradle.kts 读取 versionCode")
        hardcoded = re.findall(r"upgrade_data_contract\.py verify --version-code ([0-9]+)", source)
        self.assertEqual(hardcoded, [], "升级校验不得写死 versionCode")



    def test_emulator_script_lines_are_self_contained(self):
        """emulator script 按行拆分执行，多行 if/for 会被截断成语法错误。"""
        # reactivecircus/android-emulator-runner 把 script 逐行交给 sh -c：把多行 if 写进
        # script 时只会执行到 `if [ ... ]; then`，报 "end of file unexpected (expecting \"fi\")"。
        for workflow in sorted((ROOT / ".github" / "workflows").glob("*.yml")):
            source = workflow.read_text(encoding="utf-8")
            for match in re.finditer(r"(?ms)^\s+script: \|\n(.*?)(?=^\s{0,8}- |\Z)", source):
                for line in match[1].splitlines():
                    stripped = line.strip()
                    if not stripped or stripped.startswith("#"):
                        continue
                    self.assertFalse(
                        stripped.endswith("then") or stripped in {"fi", "done", "else", "do"},
                        f"{workflow.name}: emulator script 里有跨行结构：{stripped!r}",
                    )

    def test_release_body_comes_from_user_facing_notes(self):
        """Release 正文必须由 updates.json 生成，禁止再把技术发布说明整段当正文。"""
        self.assertNotIn('--notes-file "docs/releases/${VERSION}.md"', RELEASE)
        self.assertIn("scripts/user_release_notes.py", RELEASE)
        self.assertIn('--notes-file "$RUNNER_TEMP/release-notes.md"', RELEASE)

    def test_bundled_updates_json_is_user_facing(self):
        """内置日志只允许四个分类，不能出现开发过程章节。"""
        import json, pathlib, re
        data = json.loads(pathlib.Path("app/src/main/assets/updates.json").read_text(encoding="utf-8"))
        allowed = {"新增", "优化", "修复", "其他"}
        for note in data["releases"]:
            heads = set(re.findall(r"^#{2,4}\s*(.+)$", note.get("body", ""), re.M))
            self.assertLessEqual(heads, allowed, f"{note['version']} 出现了非用户分类: {heads - allowed}")
            for banned in ("GitHub Actions", "JVM", "Android Lint", "发布策略", "README 同步"):
                self.assertNotIn(banned, note.get("body", ""), f"{note['version']} 含开发者细节: {banned}")


    def test_master_ci_runs_are_not_cancelled_by_the_next_merge(self):
        """合并高峰期 master 门禁曾被连续取消，导致主线长期没有完整证据。"""
        match = re.search(r"(?ms)^concurrency:\n(.*?)(?=^[a-z])", CI)
        self.assertIsNotNone(match, "CI workflow must declare concurrency")
        block = match.group(1)
        self.assertIn("cancel-in-progress: ${{ github.event_name == 'pull_request' }}", block)
        # PR 仍然按 PR 号取消旧运行；push 必须按 SHA 分组，否则排队中的 master 运行会被
        # 下一次 push 顶成 cancelled（#374）。
        self.assertIn("github.event.pull_request.number || github.sha", block)

    def test_ci_is_layered_and_keeps_master_integration_evidence(self):
        """分层门禁：PR 可以按改动路径裁剪，master 不能丢完整集成证据。"""
        scope = job(CI, "scope")
        self.assertIn("docs_only", scope)
        self.assertIn("instrumented", scope)
        build = job(CI, "build")
        self.assertIn("needs: [preflight, scope]", build)
        self.assertIn("needs.scope.outputs.docs_only", build)
        preflight = job(CI, "preflight")
        self.assertIn("superseded", preflight)
        instrumented = job(CI, "instrumented")
        self.assertIn("needs: [preflight, scope]", instrumented)
        # 只在 PR 跑、master 跳过，会让主线永远没有模拟器证据。
        self.assertNotIn("if: github.event_name == 'pull_request'", instrumented)
        self.assertIn("github.event_name != 'pull_request'", instrumented)
        self.assertIn("ci:full", instrumented)

    def test_pr_tests_are_module_targeted_and_master_runs_every_module(self):
        """PR 只跑改动模块；master 必须覆盖所有带 JVM 用例的模块，不能只跑四个。"""
        scope = job(CI, "scope")
        for output in ("test_tasks", "lint", "assemble", "baseline"):
            self.assertIn(f"{output}: ${{{{ steps.scope.outputs.{output} }}}}", scope)
        build = job(CI, "build")
        self.assertIn("needs.scope.outputs.test_tasks", build)
        self.assertIn("TASKS: ${{ needs.scope.outputs.test_tasks }}", build)
        # 全量任务必须包含历史从未跑过的模块用例（任务列表在 scope 里生成）
        for module in ("common", "document", "search", "workspace", "ui", "material3", "web", "oauth", "mediagen"):
            self.assertIn(f":{module}:testDebugUnitTest", scope)
        # 裁剪只发生在 PR：master push / dispatch 无条件全量
        self.assertIn('if [ "$EVENT" != "pull_request" ]', scope)
        self.assertIn("full=true", scope)

    def test_release_lint_gate_provisions_its_own_toolchain(self):
        """Lint 是发布必过门禁，即使前面步骤被跳过也必须能真跑。

        回归案例 run 47132575236 / job 144345979816：guard contracts 先失败，
        setup-node 与 "Prepare web-ui build tools" 因此被跳过，Lint 步骤再跑
        :app:lintGithubDebug 时 :web:buildWebUi 找不到 pnpm 而失败，最终在
        Actions 上显示成一条并不存在的 "lint 违规"。所以 Lint 之前必须有一个
        同样在 !cancelled() 下执行、且自备 pnpm 的准备步骤。
        """
        build = job(RELEASE, "build")
        lint = re.search(r"(?ms)- name: Android Lint.*?(?=\n      - |\Z)", build)
        self.assertIsNotNone(lint, "release 必须保留必过的 Android Lint 步骤")
        self.assertIn("!cancelled()", lint.group(0))
        prep = re.search(r"(?ms)- name: Prepare web-ui toolchain for lint\n(.*?)(?=      - name: Android Lint)", build)
        self.assertIsNotNone(prep, "Lint 前必须有自备 web-ui 工具链的步骤")
        self.assertIn("!cancelled()", prep.group(0))
        self.assertIn("corepack prepare pnpm@", prep.group(0))
        # 安装入口可以是直接 pnpm 命令，也可以是仓库统一的 pnpm-install.sh（带重试/镜像回退）。
        # 两者都必须在 !cancelled() 的 lint 前置步骤里真实执行，不能只做版本打印。
        self.assertTrue(
            "pnpm --dir web-ui install" in prep.group(0)
            or "scripts/ci/pnpm-install.sh" in prep.group(0),
            "Lint 前置步骤必须真实安装 web-ui 依赖",
        )
        # 工具链缺失时必须明确标注“这不是 lint 违规”，不能伪装成违规结论。
        self.assertIn("not a lint violation", lint.group(0))

    def test_release_lint_gate_brings_its_own_node(self):
        """Lint 前置不能假设 Node 已经装好。

        回归案例 run 47225012577 / job 144673774330：connected 测试先失败，
        setup-node 被跳过，lint 前置只剩 `corepack` 判定，直接报
        `node/corepack unavailable; cannot provision pnpm`，签名门禁因此永远红。
        Lint 前必须有一个 !cancelled() 的 setup-node，且核心工具缺失时有 npm 兜底。
        """
        build = job(RELEASE, "build")
        node = re.search(r"(?ms)- name: Provide Node for the lint gate\n(.*?)(?=\n      - name:)", build)
        self.assertIsNotNone(node, "Lint 之前必须自备 Node")
        self.assertIn("!cancelled()", node.group(1))
        self.assertIn("actions/setup-node@v4", node.group(1))
        prep = re.search(r"(?ms)- name: Prepare web-ui toolchain for lint\n(.*?)(?=      - name: Android Lint)", build)
        self.assertIsNotNone(prep)
        self.assertIn("npm install --global pnpm@", prep.group(1), "corepack 缺失时必须有 npm 兜底")


    def test_every_workflow_gradle_call_goes_through_the_retry_wrapper(self):
        """所有工作流的 Gradle 调用都必须走 gradle-retry.sh。

        Maven Central 429 / CDN 截断是基础设施故障，裸调 ./gradlew 会把它们
        直接记成代码失败（ui-screenshots 的 assembleGithubDebug 就曾经如此）。
        """
        offenders = []
        for path in sorted((ROOT / ".github/workflows").glob("*.yml")):
            for lineno, line in enumerate(path.read_text().splitlines(), 1):
                if "./gradlew" not in line:
                    continue
                stripped = line.strip()
                if stripped.startswith("chmod ") or stripped.startswith("#"):
                    continue
                if "scripts/ci/gradle-retry.sh" not in line:
                    offenders.append(path.name + ":" + str(lineno))
        self.assertEqual([], offenders)



    def test_release_create_retry_failure_marks_step_red(self):
        """2.3.0 修复：gh release create 重试耗尽后必须明确失败，不能带着未发布
        的状态继续走到镜像同步、也不能让 job 显示成功。"""
        publish = job(RELEASE, "publish")
        self.assertIn("created=false", publish)
        self.assertIn('if [ "$created" != true ]', publish)
        self.assertIn("exit 1", publish)
        self.assertIn("for attempt in 1 2 3", publish)
        # 失败中止后不能再继续上传镜像产物
        self.assertIn("三次重试均失败", publish)

    def test_publish_gate_binds_target_version_and_candidate_sha(self):
        """发布授权必须绑定目标版本与候选 SHA：gate 前先 checkout 读源码，
        核对 versionName == VERSION，并把 candidate SHA / 目标版本写出门禁输出。"""
        publish = job(RELEASE, "publish")
        self.assertLess(
            publish.index("actions/checkout@v4"),
            publish.index("Evaluate publish gate"),
            "门禁必须在 checkout 之后执行，才能核对源码版本",
        )
        self.assertIn('grep -oE \'versionName = "[^"]+"\'', publish)
        self.assertIn("SOURCE_VERSION", publish)
        self.assertIn('"$SOURCE_VERSION" != "$VERSION"', publish)
        self.assertIn("candidate_sha=$GITHUB_SHA", publish)
        self.assertIn("target_version=$SOURCE_VERSION", publish)
        self.assertIn('--target "$GITHUB_SHA"', publish)

    def test_version_consistency_checker_is_a_build_gate(self):
        """跨产物版本一致性（gradle / release.yml / updates.json / docs/releases）
        必须作为构建门禁自动核对，不能再靠人肉同步。"""
        build = job(RELEASE, "build")
        self.assertIn("scripts/check_version_consistency.py", build)

    def test_every_emulator_workflow_declares_concurrency(self):
        """没写 concurrency 的模拟器工作流，连点几次 push 就会排出多个 45 分钟的 emulator job；
        队列被打满之后 master 门禁也要排队十几分钟（实测 17 个排队 / 1 个在跑）。"""
        missing = []
        for path in sorted((ROOT / ".github" / "workflows").glob("*.yml")):
            source = path.read_text(encoding="utf-8")
            if "android-emulator-runner" not in source:
                continue
            if not re.search(r"(?m)^concurrency:\n", source):
                missing.append(path.name)
            elif "cancel-in-progress:" not in source:
                missing.append(path.name + "(无 cancel-in-progress)")
        self.assertEqual(missing, [], "模拟器工作流缺少 concurrency: " + ", ".join(missing))

    def test_android26_evidence_watches_the_sources_its_shards_run(self):
        """API 26 兼容性作业必须监听它真正验证的源码。

        只监听工作流与脚本文件时，被验证的产物（data 层的记忆/数据库源码、schema、
        对应 androidTest）改动完全不会触发它，这份证据就变成摆设：2026-12-04 的
        `\p{IsHan}` 在 Android 8 抛 PatternSyntaxException 就是这么漏到设备上的。
        """
        workflow = (ROOT / ".github/workflows/rm-android26-compat.yml").read_text()
        paths = re.search(r"(?ms)^    paths:\n(.*?)(?=^  [a-z]|\Z)", workflow)
        self.assertIsNotNone(paths, "rm-android26-compat.yml 缺少 pull_request.paths")
        listed = {line.strip()[2:].strip() for line in paths[1].splitlines() if line.strip().startswith("- ")}
        for prefix in (
            "app/src/main/java/me/rerere/rikkahub/data/**",
            "app/src/androidTest/java/me/rerere/rikkahub/data/**",
            "app/schemas/**",
            "scripts/ci/run_rm_android26_compat.sh",
        ):
            self.assertIn(prefix, listed, "API 26 作业不再监听 " + prefix)

    def test_regression_evidence_jobs_are_event_scoped(self):
        """每个 job 只能在它需要的那个事件上跑。

        `pull_request.*` 上下文在 push 上是空的：逐 PR 的 evidence 作业如果没有事件守卫，
        主线每次合并都会拿空 BASE_SHA 跑 `git fetch`，以 exit 128 把 master 刷红
        （47280607920 就是这么红的）。反过来 fix-coverage 审计依赖完整历史，
        它在 PR 上既跑不动也重复，必须只挂在 push 上。
        """
        workflow = (ROOT / ".github/workflows/regression-evidence.yml").read_text()
        self.assertIn("pull_request:", workflow)
        self.assertIn("push:", workflow)
        self.assertIn("if: github.event_name == 'pull_request'", job(workflow, "evidence"))
        self.assertIn("if: github.event_name == 'push'", job(workflow, "fix-coverage"))
        # 两个 job 都必须带事件守卫，不能靠 checkout ref 为空时"自然失败"。
        for name in ("evidence", "fix-coverage"):
            self.assertRegex(
                job(workflow, name),
                r"(?m)^    if: github\.event_name ==",
                f"{name} 缺少 github.event_name 守卫",
            )


if __name__ == "__main__":
    unittest.main()
