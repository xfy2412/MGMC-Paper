# MGMC Paper 插件

一个 Paper 插件，用于解析和执行 MGMC 蓝图，允许您在 Paper 服务器上使用与 MGMC NeoForge 模组相同的蓝图文件。

## 功能

- 加载和解析 MGMC 蓝图文件 (.mgmcbp)
- 基于事件执行蓝图逻辑
- 支持基本事件类型（方块破坏、玩家加入、实体死亡、爆炸）
- 支持基本节点类型（爆炸、杀死实体）
- 管理蓝图的命令系统
- 通过 mappings.json 进行配置

## 安装

1. 使用 Maven 构建插件：
   ```
   mvn clean package
   ```

2. 将生成的 JAR 文件从 `target` 目录复制到 Paper 服务器的 `plugins` 目录。

3. 启动或重启服务器以生成插件的数据目录结构。

4. 将您的 MGMC 蓝图文件 (.mgmcbp) 放入 `plugins/MGMC-Paper/blueprints` 目录。

5. 在 `plugins/MGMC-Paper/mappings.json` 文件中配置事件映射。

## 配置

### mappings.json

`mappings.json` 文件用于将事件映射到蓝图。示例：

```json
{
  "mappings": {
    "mgmc:on_break_block": [
      "测试.json"
    ],
    "mgmc:on_player_join": [
      "测试.json"
    ]
  }
}
```

此配置告诉插件在方块被破坏或玩家加入时执行 "测试.json" 蓝图。

## 命令

- `/mgmc reload` - 重新加载所有蓝图和映射
- `/mgmc list` - 列出所有已加载的蓝图

## 支持的事件类型

- `mgmc:on_break_block` - 当方块被破坏时触发
- `mgmc:on_player_join` - 当玩家加入服务器时触发
- `mgmc:on_entity_death` - 当实体死亡时触发
- `mgmc:on_explosion` - 当发生爆炸时触发

## 支持的节点类型

- `mgmc:explosion` - 在指定位置创建爆炸
- `mgmc:kill_entity` - 杀死指定实体

## 工作原理

1. 插件在启动时从 `blueprints` 目录加载蓝图文件。
2. 解析每个蓝图文件的 JSON 结构。
3. 当事件被触发时（例如，方块被破坏），检查是否有任何蓝图映射到该事件。
4. 对于每个映射的蓝图，执行相应的事件节点并通过连接的节点跟随执行流程。
5. 通过执行适当的 Paper API 方法处理每种节点类型（例如，为爆炸节点创建爆炸）。

## 限制

- 此插件正在开发中，仅支持有限的事件和节点类型。
- 它不支持原始 MGMC 模组的所有功能，例如客户端节点或复杂逻辑。
- 它可能无法处理所有边缘情况或复杂的蓝图结构。

## 贡献

欢迎贡献！如果您遇到任何问题或有改进建议，请随时提交拉取请求或打开问题。

## 许可证

此项目采用 MIT 许可证 - 有关详细信息，请参阅 LICENSE 文件。
