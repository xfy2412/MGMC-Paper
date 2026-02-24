# MGMC Paper 插件

一个 Paper 插件，用于解析和执行 MGMC 蓝图，允许您在 Paper 服务器上使用与 MGMC NeoForge 模组相同的蓝图文件。

## 功能

- 加载和解析 MGMC 蓝图文件 (.mgmcbp)
- 基于事件执行蓝图逻辑
- 支持基本事件类型（方块破坏、玩家加入、实体死亡、爆炸）
- 支持基本节点类型（爆炸、杀死实体、聊天输出）
- 管理蓝图的命令系统，支持命令自动补全
- 通过 GUI 菜单管理蓝图（/mgmc menu）
- 分组系统，支持蓝图分组和玩家分组
- 规则系统，支持复杂的访问控制规则
- 帮助命令系统，支持语言文件自定义
- 自动检测蓝图中的触发器并创建映射文件

## 安装

1. 使用 Maven 构建插件：
   ```
   mvn clean package
   ```

2. 将生成的 JAR 文件从 `target` 目录复制到 Paper 服务器的 `plugins` 目录。

3. 启动或重启服务器以生成插件的数据目录结构。

4. 将您的 MGMC 蓝图文件 (.mgmcbp) 放入 `plugins/MGMC-Paper/blueprints` 目录。

5. 插件会自动检测蓝图中的触发器并创建映射文件。

## 配置

### config.yml

插件的主要配置文件，位于 `plugins/MGMC-Paper/config.yml`：

```yaml
debug: false
blueprints-dir: blueprints
mappings-file: mappings.json
groups-file: groups.json
rules-file: rules.json
```

### mappings.json

`mappings.json` 文件用于将事件映射到蓝图。插件会自动从蓝图中提取触发器并创建此文件。

### groups.json

`groups.json` 文件用于存储分组数据，包括蓝图分组和玩家分组。

### rules.json

`rules.json` 文件用于存储规则数据，定义哪些玩家会触发哪些蓝图。

### messages/zh-cn/help.json

帮助信息语言文件，可自定义命令帮助文本。

## 命令

### 基本命令
- `/mgmc reload` - 重新加载所有蓝图、分组和规则
- `/mgmc list` - 列出所有已加载的蓝图
- `/mgmc menu` - 打开蓝图管理菜单
- `/mgmc test` - 运行性能测试（未进行稳定性测试）

### 分组命令
- `/mgmc group blueprint <list|create|delete|rename|add|remove|view>` - 管理蓝图分组
- `/mgmc group player <list|create|delete|rename|add|remove|view>` - 管理玩家分组

### 规则命令
- `/mgmc rule <new|delete|rename|list|set>` - 管理规则

### 帮助命令
- `/mgmc help [command]` - 显示命令帮助信息

## 支持的事件类型

- `mgmc:on_break_block` - 当方块被破坏时触发
- `mgmc:on_player_join` - 当玩家加入服务器时触发
- `mgmc:on_entity_death` - 当实体死亡时触发
- `mgmc:on_explosion` - 当发生爆炸时触发

## 支持的节点类型

- `mgmc:explosion` - 在指定位置创建爆炸
- `mgmc:kill_entity` - 杀死指定实体
- `mgmc:print_chat` - 输出聊天消息

## 分组系统

### 蓝图分组
- 使用 `/mgmc group blueprint` 命令管理
- 支持使用 `#b` + 序号的格式引用分组（例如 `#b1`）

### 玩家分组
- 使用 `/mgmc group player` 命令管理
- 支持使用 `#p` + 序号的格式引用分组（例如 `#p1`）

## 规则系统

规则系统用于控制哪些玩家可以执行哪些蓝图。规则格式示例：

```
#all #all
```

这表示所有玩家可以执行所有蓝图。

## 工作原理

1. 插件在启动时从 `blueprints` 目录加载蓝图文件。
2. 解析每个蓝图文件的 JSON 结构，提取触发器并创建映射。
3. 当事件被触发时（例如，方块被破坏），检查是否有任何蓝图映射到该事件。
4. 对于每个映射的蓝图，执行相应的事件节点并通过连接的节点跟随执行流程。
5. 通过执行适当的 Paper API 方法处理每种节点类型（例如，为爆炸节点创建爆炸）。

## 执行逻辑

1. 当事件触发时，插件查找匹配的事件节点。
2. 执行事件节点，并触发其输出连接的节点。
3. 对于每个连接的节点，递归执行其输出连接的节点。
4. 按照连接在 JSON 数组中的顺序执行节点。

## 限制

- 此插件正在开发中，可能不支持所有 MGMC 模组的功能。
- 它可能无法处理所有边缘情况或复杂的蓝图结构。

## 贡献

欢迎贡献！如果您遇到任何问题或有改进建议，请随时提交拉取请求或打开问题。

## 许可证

此项目采用 MIT 许可证 - 有关详细信息，请参阅 LICENSE 文件。
