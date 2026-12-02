## 变更说明

<!-- 这个 PR 做了什么，为什么 -->

## 关联

<!-- 任务编号（RM-xxx）、Issue、上游提交 SHA -->

## 风险与数据影响

<!-- 是否触碰数据库/备份/记忆/附件/凭据/Web 服务；迁移是否可回滚 -->

## 验证

- [ ] `./gradlew :ai:testDebugUnitTest :app:testGithubDebugUnitTest` 通过
- [ ] `./gradlew :app:lintGithubDebug` 无新增 error
- [ ] `python3 -m unittest discover -s scripts -p 'test_*.py'` 通过
- [ ] 数据库迁移 / 备份恢复改动已附回滚用例
- [ ] 无密钥、Token、聊天正文、个人记忆、签名文件入库
- [ ] 未删除失败测试或放宽断言

## 未验证项

<!-- 明确列出：真机、双设备、真实模型/WebDAV/S3、性能数据等。没有就写「无」 -->

## 发布与品牌检查

- [ ] 如涉及界面，已检查深色主题、无障碍及品牌一致性
- [ ] 如涉及发布，已检查包名、签名、版本码及更新地址
- [ ] 保留必要版权、许可证及来源说明

不适用的项目请注明原因。
