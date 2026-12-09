package me.rerere.rikkahub.ui.pages.extensions.workspace

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.FileEdit
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.model.GenUiDocumentCodec
import me.rerere.rikkahub.ui.components.genui.GenUiRenderer
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.workspace.WorkspaceStorageArea
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun WorkspaceGenUiPage(
    id: String,
    vm: WorkspaceGenUiVM = koinViewModel(parameters = { parametersOf(id) }),
) {
    val navController = LocalNavController.current
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var values by rememberSaveable(id) { mutableStateOf<Map<String, String>>(emptyMap()) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("交互式 UI") },
                navigationIcon = { BackButton() },
                actions = {
                    androidx.compose.material3.IconButton(onClick = vm::refresh) {
                        androidx.compose.material3.Icon(HugeIcons.Refresh01, contentDescription = "刷新")
                    }
                    androidx.compose.material3.IconButton(
                        onClick = {
                            navController.navigate(
                                Screen.WorkspaceFileEditor(
                                    id = id,
                                    area = WorkspaceStorageArea.FILES.name,
                                    path = WorkspaceGenUiVM.UI_PATH,
                                )
                            )
                        },
                    ) {
                        androidx.compose.material3.Icon(HugeIcons.FileEdit, contentDescription = "编辑源文件")
                    }
                },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(RmSpace.Lg.value)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
        ) {
            when (val current = state) {
                GenUiPageState.Loading -> Text("正在读取 UI 描述…")
                GenUiPageState.Empty -> {
                    Text("这个项目还没有交互式 UI。", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "让 AI 使用工作区工具把版本化 JSON 写入 ${WorkspaceGenUiVM.UI_PATH}，" +
                            "或用右上角编辑源文件手动创建。",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                is GenUiPageState.Error -> {
                    Text("UI 描述不可用", style = MaterialTheme.typography.titleMedium)
                    Text(current.message, color = MaterialTheme.colorScheme.error)
                    Button(onClick = vm::refresh) { Text("重试") }
                }

                is GenUiPageState.Ready -> GenUiRenderer(
                    document = current.document,
                    values = values,
                    onValueChange = { controlId, value ->
                        values = values + (controlId to value.take(GenUiDocumentCodec.MAX_STRING))
                    },
                    onAction = { action ->
                        scope.launch {
                            snackbar.showSnackbar("已提交 ${action.controlId}（${action.values.size} 个字段）")
                        }
                    },
                )
            }
        }
    }
}
