package ltd.opens.mg.paper;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class MGMCPlugin extends JavaPlugin implements Listener, org.bukkit.command.TabExecutor {

    private final Map<String, BlueprintData> blueprints = new HashMap<>();
    private final Map<String, List<String>> eventMappings = new HashMap<>();
    private final Map<Integer, GroupData> blueprintGroups = new HashMap<>(); // 蓝图分组
    private final Map<Integer, GroupData> playerGroups = new HashMap<>(); // 玩家分组
    private int lastBlueprintGroupId = 0; // 最后分配的蓝图分组ID
    private int lastPlayerGroupId = 0; // 最后分配的玩家分组ID
    
    // 分组数据类
    private static class GroupData {
        private String name;
        private final List<String> members;
        
        public GroupData(String name) {
            this.name = name;
            this.members = new ArrayList<>();
        }
        
        public String getName() {
            return name;
        }
        
        public void setName(String name) {
            this.name = name;
        }
        
        public List<String> getMembers() {
            return members;
        }
    }
    private final Map<Integer, RuleData> rules = new HashMap<>(); // 规则系统
    private int lastRuleId = 0; // 最后分配的规则ID
    private JsonObject helpMessages = null; // 帮助信息
    private boolean debugMode = false;
    private java.io.PrintWriter debugWriter = null;

    @Override
    public void onEnable() {
        // 加载配置文件
        saveDefaultConfig();
        debugMode = getConfig().getBoolean("debug", false);
        
        // 初始化调试日志
        if (debugMode) {
            initDebugLogger();
        }
        
        // 注册事件监听器
        Bukkit.getPluginManager().registerEvents(this, this);
        
        // 注册命令的TabCompleter
        this.getCommand("mgmc").setExecutor(this);
        this.getCommand("mgmc").setTabCompleter(this);
        
        // 注册菜单点击事件监听器
        Bukkit.getPluginManager().registerEvents(new org.bukkit.event.Listener() {
            @EventHandler
            public void onInventoryClick(org.bukkit.event.inventory.InventoryClickEvent event) {
                // 检查是否是我们的蓝图管理菜单
                if (event.getView().getTitle().equals("MGMC 蓝图管理")) {
                    event.setCancelled(true); // 取消默认点击行为
                    
                    org.bukkit.inventory.ItemStack clickedItem = event.getCurrentItem();
                    if (clickedItem == null || clickedItem.getType() == org.bukkit.Material.AIR) {
                        return;
                    }
                    
                    org.bukkit.entity.Player player = (org.bukkit.entity.Player) event.getWhoClicked();
                    
                    // 处理点击事件
                    handleMenuClick(player, event.getSlot(), clickedItem, event.getInventory());
                }
            }
        }, this);
        
        // 先加载现有映射配置
        loadMappings();
        
        // 加载分组数据
        loadGroups();
        
        // 加载规则数据
        loadRules();
        
        // 加载帮助信息
        loadHelpMessages();
        
        // 再加载蓝图文件（会提取触发器并添加到映射中）
        loadBlueprints();
        
        getLogger().info("MGMC Paper 插件已启用！");
        if (debugMode) {
            getLogger().info("调试模式已开启，详细日志将记录在 debug.log 文件中");
        }
    }

    @Override
    public void onDisable() {
        // 保存分组数据
        saveGroups();
        
        // 保存规则数据
        saveRules();
        
        blueprints.clear();
        eventMappings.clear();
        blueprintGroups.clear();
        playerGroups.clear();
        rules.clear();
        
        // 关闭调试日志
        if (debugWriter != null) {
            debugWriter.close();
            debugWriter = null;
        }
        
        getLogger().info("MGMC Paper 插件已禁用！");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("mgmc")) {
            return false;
        }

        // 检查是否为OP
        if (!sender.isOp()) {
            sender.sendMessage("§c你没有权限执行此命令！");
            return true;
        }

        if (args.length == 0) {
            sender.sendMessage("/mgmc <reload|list|menu|enable|disable>");
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "reload":
                blueprints.clear();
                eventMappings.clear();
                blueprintGroups.clear();
                playerGroups.clear();
                rules.clear();
                loadMappings();
                loadGroups();
                loadRules();
                loadBlueprints();
                sender.sendMessage("§aMGMC 蓝图、分组和规则已重新加载！");
                break;
            case "list":
                sender.sendMessage("§6已加载的蓝图：");
                for (String blueprintName : blueprints.keySet()) {
                    sender.sendMessage("- " + blueprintName);
                }
                if (blueprints.isEmpty()) {
                    sender.sendMessage("§7没有加载蓝图。");
                }
                break;
            case "menu":
                if (sender instanceof org.bukkit.entity.Player player) {
                    openBlueprintMenu(player);
                } else {
                    sender.sendMessage("§c此命令只能由玩家执行！");
                }
                break;
            case "rule":
                handleRuleCommand(sender, args);
                break;
            case "group":
                handleGroupCommand(sender, args);
                break;
            case "help":
                handleHelpCommand(sender, args);
                break;
            case "test":
                testPerformance(sender);
                break;
            default:
                sender.sendMessage("/mgmc <reload|list|menu|rule|group|help|test>");
        }

        return true;
    }

    private void openBlueprintMenu(org.bukkit.entity.Player player) {
        // 创建一个20行高的菜单（大型箱子，最大6行）
        // 由于Bukkit限制，最大只能创建6行的箱子界面
        // 我们将创建一个6行的菜单，并在其中显示蓝图信息和控制按钮
        int rows = 6; // 最大6行
        String title = "MGMC 蓝图管理";
        org.bukkit.inventory.Inventory menu = Bukkit.createInventory(player, rows * 9, title);
        
        // 填充菜单内容
        fillMenu(menu);
        
        // 打开菜单给玩家
        player.openInventory(menu);
    }

    private void fillMenu(org.bukkit.inventory.Inventory menu) {
        // 清空菜单
        menu.clear();
        
        // 添加标题物品
        org.bukkit.inventory.ItemStack titleItem = new org.bukkit.inventory.ItemStack(org.bukkit.Material.BOOK);
        org.bukkit.inventory.meta.ItemMeta titleMeta = titleItem.getItemMeta();
        titleMeta.setDisplayName("§6MGMC 蓝图管理");
        java.util.List<String> titleLore = new java.util.ArrayList<>();
        titleLore.add("§7使用此菜单管理你的蓝图");
        titleLore.add("§7点击按钮来激活或禁用蓝图");
        titleMeta.setLore(titleLore);
        titleItem.setItemMeta(titleMeta);
        menu.setItem(4, titleItem);
        
        // 添加蓝图信息
        int slot = 9; // 从第二行开始
        for (String blueprintName : blueprints.keySet()) {
            if (slot >= menu.getSize()) break;
            
            BlueprintData blueprint = blueprints.get(blueprintName);
            if (blueprint == null) continue;
            
            // 根据蓝图状态选择物品材料和显示名称
            org.bukkit.Material material = blueprint.isEnabled() ? org.bukkit.Material.PAPER : org.bukkit.Material.BARRIER;
            org.bukkit.inventory.ItemStack blueprintItem = new org.bukkit.inventory.ItemStack(material);
            org.bukkit.inventory.meta.ItemMeta blueprintMeta = blueprintItem.getItemMeta();
            
            if (blueprint.isEnabled()) {
                blueprintMeta.setDisplayName("§a" + blueprintName);
            } else {
                blueprintMeta.setDisplayName("§c" + blueprintName);
            }
            
            java.util.List<String> blueprintLore = new java.util.ArrayList<>();
            if (blueprint.isEnabled()) {
                blueprintLore.add("§7状态: §a已激活");
                blueprintLore.add("§7点击以禁用");
            } else {
                blueprintLore.add("§7状态: §c已禁用");
                blueprintLore.add("§7点击以启用");
            }
            blueprintMeta.setLore(blueprintLore);
            blueprintItem.setItemMeta(blueprintMeta);
            menu.setItem(slot, blueprintItem);
            slot++;
        }
        
        // 添加控制按钮
        // 刷新按钮
        org.bukkit.inventory.ItemStack refreshItem = new org.bukkit.inventory.ItemStack(org.bukkit.Material.ARROW);
        org.bukkit.inventory.meta.ItemMeta refreshMeta = refreshItem.getItemMeta();
        refreshMeta.setDisplayName("§b刷新菜单");
        java.util.List<String> refreshLore = new java.util.ArrayList<>();
        refreshLore.add("§7重新加载蓝图列表");
        refreshMeta.setLore(refreshLore);
        refreshItem.setItemMeta(refreshMeta);
        menu.setItem(menu.getSize() - 9, refreshItem);
        
        // 关闭按钮
        org.bukkit.inventory.ItemStack closeItem = new org.bukkit.inventory.ItemStack(org.bukkit.Material.BARRIER);
        org.bukkit.inventory.meta.ItemMeta closeMeta = closeItem.getItemMeta();
        closeMeta.setDisplayName("§c关闭菜单");
        java.util.List<String> closeLore = new java.util.ArrayList<>();
        closeLore.add("§7关闭此菜单");
        closeMeta.setLore(closeLore);
        closeItem.setItemMeta(closeMeta);
        menu.setItem(menu.getSize() - 1, closeItem);
    }

    private void handleMenuClick(org.bukkit.entity.Player player, int slot, org.bukkit.inventory.ItemStack clickedItem, org.bukkit.inventory.Inventory menu) {
        // 检查是否是控制按钮
        if (slot == menu.getSize() - 9) {
            // 刷新按钮
            player.sendMessage("§b刷新蓝图列表中...");
            blueprints.clear();
            eventMappings.clear();
            loadMappings();
            loadBlueprints();
            openBlueprintMenu(player);
            player.sendMessage("§a蓝图列表已刷新！");
        } else if (slot == menu.getSize() - 1) {
            // 关闭按钮
            player.closeInventory();
        } else if (slot >= 9 && slot < menu.getSize() - 9) {
            // 处理蓝图点击
            String blueprintName = getBlueprintNameFromSlot(slot);
            if (blueprintName != null) {
                BlueprintData blueprint = blueprints.get(blueprintName);
                if (blueprint != null) {
                    // 切换蓝图状态
                    blueprint.setEnabled(!blueprint.isEnabled());
                    player.sendMessage("§a蓝图 " + blueprintName + " 已" + (blueprint.isEnabled() ? "启用" : "禁用") + "！");
                    // 重新打开菜单以更新显示
                    openBlueprintMenu(player);
                }
            }
        }
    }

    private String getBlueprintNameFromSlot(int slot) {
        // 从第二行开始计算蓝图索引
        int blueprintIndex = slot - 9;
        if (blueprintIndex < 0) return null;
        
        int currentIndex = 0;
        for (String blueprintName : blueprints.keySet()) {
            if (currentIndex == blueprintIndex) {
                return blueprintName;
            }
            currentIndex++;
        }
        return null;
    }

    private void handleGroupCommand(CommandSender sender, String[] args) {
        // 检查参数长度
        if (args.length < 2) {
            sender.sendMessage("§c用法: /mgmc group <blueprint|player> <list|create|delete|rename|add|remove|view>");
            return;
        }
        
        String groupType = args[1].toLowerCase();
        // 检查分组类型
        if (!groupType.equals("blueprint") && !groupType.equals("player")) {
            sender.sendMessage("§c分组类型必须是 'blueprint' 或 'player'！");
            return;
        }
        
        // 检查操作类型
        if (args.length < 3) {
            sender.sendMessage("§c请指定操作类型: list, create, delete, rename, add, remove, view");
            return;
        }
        
        String operation = args[2].toLowerCase();
        // 检查操作类型是否有效
        switch (operation) {
            case "list":
                listGroups(sender, groupType);
                break;
            case "create":
                if (args.length < 4) {
                    sender.sendMessage("§c用法: /mgmc group " + groupType + " create <分组名称>");
                } else {
                    createGroup(sender, groupType, args[3]);
                }
                break;
            case "delete":
                if (args.length < 4) {
                    sender.sendMessage("§c用法: /mgmc group " + groupType + " delete <分组名称或编号>");
                } else {
                    // 使用分组选择器查找分组
                    String groupName = groupType.equals("blueprint") ? findBlueprintGroupByNameOrId(args[3]) : findPlayerGroupByNameOrId(args[3]);
                    if (groupName == null) {
                        sender.sendMessage("§c分组不存在！");
                        return;
                    }
                    deleteGroup(sender, groupType, groupName);
                }
                break;
            case "rename":
                if (args.length < 5) {
                    sender.sendMessage("§c用法: /mgmc group " + groupType + " rename <旧分组名称或编号> <新分组名称>");
                } else {
                    // 使用分组选择器查找旧分组
                    String oldGroupName = groupType.equals("blueprint") ? findBlueprintGroupByNameOrId(args[3]) : findPlayerGroupByNameOrId(args[3]);
                    if (oldGroupName == null) {
                        sender.sendMessage("§c旧分组不存在！");
                        return;
                    }
                    renameGroup(sender, groupType, oldGroupName, args[4]);
                }
                break;
            case "add":
                if (args.length < 5) {
                    sender.sendMessage("§c用法: /mgmc group " + groupType + " add <分组名称或编号> <" + (groupType.equals("blueprint") ? "蓝图名称" : "玩家名称") + ">");
                } else {
                    // 使用分组选择器查找分组
                    String groupName = groupType.equals("blueprint") ? findBlueprintGroupByNameOrId(args[3]) : findPlayerGroupByNameOrId(args[3]);
                    if (groupName == null) {
                        sender.sendMessage("§c分组不存在！");
                        return;
                    }
                    addToGroup(sender, groupType, groupName, args[4]);
                }
                break;
            case "remove":
                if (args.length < 5) {
                    sender.sendMessage("§c用法: /mgmc group " + groupType + " remove <分组名称或编号> <" + (groupType.equals("blueprint") ? "蓝图名称" : "玩家名称") + ">");
                } else {
                    // 使用分组选择器查找分组
                    String groupName = groupType.equals("blueprint") ? findBlueprintGroupByNameOrId(args[3]) : findPlayerGroupByNameOrId(args[3]);
                    if (groupName == null) {
                        sender.sendMessage("§c分组不存在！");
                        return;
                    }
                    removeFromGroup(sender, groupType, groupName, args[4]);
                }
                break;
            case "view":
                if (args.length < 4) {
                    sender.sendMessage("§c用法: /mgmc group " + groupType + " view <分组名称或编号>");
                } else {
                    // 使用分组选择器查找分组
                    String groupName = groupType.equals("blueprint") ? findBlueprintGroupByNameOrId(args[3]) : findPlayerGroupByNameOrId(args[3]);
                    if (groupName == null) {
                        sender.sendMessage("§c分组不存在！");
                        return;
                    }
                    viewGroup(sender, groupType, groupName);
                }
                break;
            default:
                sender.sendMessage("§c无效的操作类型！请使用: list, create, delete, rename, add, remove, view");
        }
    }

    private void listGroups(CommandSender sender, String groupType) {
        Map<Integer, GroupData> groups = groupType.equals("blueprint") ? blueprintGroups : playerGroups;
        
        if (groups.isEmpty()) {
            sender.sendMessage("§7没有" + (groupType.equals("blueprint") ? "蓝图" : "玩家") + "分组。");
            return;
        }
        
        sender.sendMessage("§6现有的" + (groupType.equals("blueprint") ? "蓝图" : "玩家") + "分组：");
        for (Map.Entry<Integer, GroupData> entry : groups.entrySet()) {
            int groupId = entry.getKey();
            GroupData group = entry.getValue();
            sender.sendMessage("- " + (groupType.equals("blueprint") ? "#b" : "#p") + groupId + " - " + group.getName() + " (" + group.getMembers().size() + "个成员)");
        }
    }

    private void createGroup(CommandSender sender, String groupType, String groupName) {
        // 检查分组名称是否已存在
        if (groupType.equals("blueprint")) {
            for (GroupData group : blueprintGroups.values()) {
                if (group.getName().equals(groupName)) {
                    sender.sendMessage("§c蓝图分组 " + groupName + " 已存在！");
                    return;
                }
            }
        } else {
            for (GroupData group : playerGroups.values()) {
                if (group.getName().equals(groupName)) {
                    sender.sendMessage("§c玩家分组 " + groupName + " 已存在！");
                    return;
                }
            }
        }
        
        // 为新分组分配ID并创建
        if (groupType.equals("blueprint")) {
            int groupId = getNextAvailableBlueprintGroupId();
            blueprintGroups.put(groupId, new GroupData(groupName));
            lastBlueprintGroupId = groupId;
        } else {
            int groupId = getNextAvailablePlayerGroupId();
            playerGroups.put(groupId, new GroupData(groupName));
            lastPlayerGroupId = groupId;
        }
        
        sender.sendMessage("§a成功创建" + (groupType.equals("blueprint") ? "蓝图" : "玩家") + "分组: " + groupName);
        saveGroups();
        updateMemoryMappings();
    }
    
    /**
     * 获取下一个可用的蓝图分组ID
     */
    private int getNextAvailableBlueprintGroupId() {
        int candidateId = lastBlueprintGroupId + 1;
        while (blueprintGroups.containsKey(candidateId)) {
            candidateId++;
        }
        return candidateId;
    }
    
    /**
     * 获取下一个可用的玩家分组ID
     */
    private int getNextAvailablePlayerGroupId() {
        int candidateId = lastPlayerGroupId + 1;
        while (playerGroups.containsKey(candidateId)) {
            candidateId++;
        }
        return candidateId;
    }

    private void deleteGroup(CommandSender sender, String groupType, String groupName) {
        // 查找分组ID
        Integer groupId = null;
        if (groupType.equals("blueprint")) {
            for (Map.Entry<Integer, GroupData> entry : blueprintGroups.entrySet()) {
                if (entry.getValue().getName().equals(groupName)) {
                    groupId = entry.getKey();
                    break;
                }
            }
        } else {
            for (Map.Entry<Integer, GroupData> entry : playerGroups.entrySet()) {
                if (entry.getValue().getName().equals(groupName)) {
                    groupId = entry.getKey();
                    break;
                }
            }
        }
        
        if (groupId == null) {
            sender.sendMessage("§c分组 " + groupName + " 不存在！");
            return;
        }
        
        // 删除分组
        if (groupType.equals("blueprint")) {
            blueprintGroups.remove(groupId);
        } else {
            playerGroups.remove(groupId);
        }
        
        sender.sendMessage("§a成功删除" + (groupType.equals("blueprint") ? "蓝图" : "玩家") + "分组: " + groupName);
        saveGroups();
        updateMemoryMappings();
    }

    private void renameGroup(CommandSender sender, String groupType, String oldName, String newName) {
        // 检查新分组名称是否已存在
        if (groupType.equals("blueprint")) {
            for (GroupData group : blueprintGroups.values()) {
                if (group.getName().equals(newName)) {
                    sender.sendMessage("§c蓝图分组 " + newName + " 已存在！");
                    return;
                }
            }
        } else {
            for (GroupData group : playerGroups.values()) {
                if (group.getName().equals(newName)) {
                    sender.sendMessage("§c玩家分组 " + newName + " 已存在！");
                    return;
                }
            }
        }
        
        // 查找并更新分组
        boolean found = false;
        if (groupType.equals("blueprint")) {
            for (GroupData group : blueprintGroups.values()) {
                if (group.getName().equals(oldName)) {
                    group.setName(newName);
                    found = true;
                    break;
                }
            }
        } else {
            for (GroupData group : playerGroups.values()) {
                if (group.getName().equals(oldName)) {
                    group.setName(newName);
                    found = true;
                    break;
                }
            }
        }
        
        if (!found) {
            sender.sendMessage("§c旧分组名称 " + oldName + " 不存在！");
            return;
        }
        
        sender.sendMessage("§a成功将分组 " + oldName + " 重命名为: " + newName);
        saveGroups();
        updateMemoryMappings();
    }

    private void addToGroup(CommandSender sender, String groupType, String groupName, String memberName) {
        // 查找分组
        GroupData group = null;
        if (groupType.equals("blueprint")) {
            for (GroupData g : blueprintGroups.values()) {
                if (g.getName().equals(groupName)) {
                    group = g;
                    break;
                }
            }
        } else {
            for (GroupData g : playerGroups.values()) {
                if (g.getName().equals(groupName)) {
                    group = g;
                    break;
                }
            }
        }
        
        if (group == null) {
            sender.sendMessage("§c分组 " + groupName + " 不存在！");
            return;
        }
        
        // 检查成员是否存在
        if (groupType.equals("blueprint")) {
            if (!blueprints.containsKey(memberName)) {
                sender.sendMessage("§c蓝图 " + memberName + " 不存在！");
                return;
            }
        }
        
        List<String> members = group.getMembers();
        if (members.contains(memberName)) {
            sender.sendMessage("§c" + (groupType.equals("blueprint") ? "蓝图" : "玩家") + " " + memberName + " 已在分组中！");
            return;
        }
        
        members.add(memberName);
        sender.sendMessage("§a成功将" + (groupType.equals("blueprint") ? "蓝图" : "玩家") + " " + memberName + " 添加到分组 " + groupName + "！");
        saveGroups();
        updateMemoryMappings();
    }

    private void removeFromGroup(CommandSender sender, String groupType, String groupName, String memberName) {
        // 查找分组
        GroupData group = null;
        if (groupType.equals("blueprint")) {
            for (GroupData g : blueprintGroups.values()) {
                if (g.getName().equals(groupName)) {
                    group = g;
                    break;
                }
            }
        } else {
            for (GroupData g : playerGroups.values()) {
                if (g.getName().equals(groupName)) {
                    group = g;
                    break;
                }
            }
        }
        
        if (group == null) {
            sender.sendMessage("§c分组 " + groupName + " 不存在！");
            return;
        }
        
        List<String> members = group.getMembers();
        if (!members.contains(memberName)) {
            sender.sendMessage("§c" + (groupType.equals("blueprint") ? "蓝图" : "玩家") + " " + memberName + " 不在分组中！");
            return;
        }
        
        members.remove(memberName);
        sender.sendMessage("§a成功将" + (groupType.equals("blueprint") ? "蓝图" : "玩家") + " " + memberName + " 从分组 " + groupName + " 移除！");
        saveGroups();
        updateMemoryMappings();
    }

    private void viewGroup(CommandSender sender, String groupType, String groupName) {
        // 查找分组
        GroupData group = null;
        Integer groupId = null;
        if (groupType.equals("blueprint")) {
            for (Map.Entry<Integer, GroupData> entry : blueprintGroups.entrySet()) {
                if (entry.getValue().getName().equals(groupName)) {
                    group = entry.getValue();
                    groupId = entry.getKey();
                    break;
                }
            }
        } else {
            for (Map.Entry<Integer, GroupData> entry : playerGroups.entrySet()) {
                if (entry.getValue().getName().equals(groupName)) {
                    group = entry.getValue();
                    groupId = entry.getKey();
                    break;
                }
            }
        }
        
        if (group == null) {
            sender.sendMessage("§c分组 " + groupName + " 不存在！");
            return;
        }
        
        List<String> members = group.getMembers();
        
        sender.sendMessage("§6分组 " + groupName + " (ID: " + groupId + ") 的成员：");
        if (members.isEmpty()) {
            sender.sendMessage("§7无成员");
        } else {
            for (String memberName : members) {
                sender.sendMessage("- " + memberName);
            }
        }
    }

    private void handleRuleCommand(CommandSender sender, String[] args) {
        // 检查参数长度
        if (args.length < 2) {
            sender.sendMessage("§c用法: /mgmc rule <new|delete|rename|list|set> [规则名] [玩家对象] [蓝图对象]");
            return;
        }
        
        String operation = args[1].toLowerCase();
        
        switch (operation) {
            case "new":
                handleRuleNew(sender, args);
                break;
            case "delete":
                handleRuleDelete(sender, args);
                break;
            case "rename":
                handleRuleRename(sender, args);
                break;
            case "list":
                handleRuleList(sender);
                break;
            case "set":
                handleRuleSet(sender, args);
                break;
            default:
                sender.sendMessage("§c无效的操作类型！请使用: new, delete, rename, list, set");
        }
    }

    private void handleRuleNew(CommandSender sender, String[] args) {
        // 生成新的规则ID
        int newRuleId = getNextAvailableRuleId();
        
        // 获取规则名称（可选）
        String ruleName = null;
        if (args.length >= 3) {
            ruleName = args[2];
        }
        
        // 创建新规则
        RuleData newRule = new RuleData(newRuleId, ruleName, "", "");
        rules.put(newRuleId, newRule);
        
        // 更新最后分配的规则ID
        lastRuleId = newRuleId;
        
        sender.sendMessage("§a成功创建规则: " + newRule.getDisplayName());
        saveRules();
    }

    private void handleRuleDelete(CommandSender sender, String[] args) {
        // 检查参数长度
        if (args.length < 3) {
            sender.sendMessage("§c用法: /mgmc rule delete <规则名或ID>");
            return;
        }
        
        // 查找规则
        RuleData rule = findRuleByNameOrId(args[2]);
        if (rule == null) {
            sender.sendMessage("§c规则 " + args[2] + " 不存在！");
            return;
        }
        
        // 删除规则
        rules.remove(rule.getId());
        sender.sendMessage("§a成功删除规则: " + rule.getDisplayName());
        saveRules();
    }

    private void handleRuleRename(CommandSender sender, String[] args) {
        // 检查参数长度
        if (args.length < 4) {
            sender.sendMessage("§c用法: /mgmc rule rename <规则名或ID> <新规则名>");
            return;
        }
        
        // 查找规则
        RuleData rule = findRuleByNameOrId(args[2]);
        if (rule == null) {
            sender.sendMessage("§c规则 " + args[2] + " 不存在！");
            return;
        }
        
        // 重命名规则
        String newName = args[3];
        rule.setName(newName);
        sender.sendMessage("§a成功将规则重命名为: " + rule.getDisplayName());
        saveRules();
    }

    private void handleRuleList(CommandSender sender) {
        if (rules.isEmpty()) {
            sender.sendMessage("§7没有规则。");
            return;
        }
        
        // 按照首字母顺序排序规则
        List<RuleData> sortedRules = new ArrayList<>(rules.values());
        sortedRules.sort((r1, r2) -> {
            String name1 = r1.getDisplayName();
            String name2 = r2.getDisplayName();
            return name1.compareToIgnoreCase(name2);
        });
        
        sender.sendMessage("§6现有的规则：");
        for (RuleData rule : sortedRules) {
            sender.sendMessage("- " + rule.getDisplayName() + " (ID: " + rule.getId() + ")");
            if (!rule.getPlayerObject().isEmpty()) {
                sender.sendMessage("  玩家对象: " + rule.getPlayerObject());
            }
            if (!rule.getBlueprintObject().isEmpty()) {
                sender.sendMessage("  蓝图对象: " + rule.getBlueprintObject());
            }
        }
    }

    private void handleRuleSet(CommandSender sender, String[] args) {
        // 检查参数长度
        if (args.length < 3) {
            sender.sendMessage("§c用法: /mgmc rule set <规则名或ID> [玩家对象] [蓝图对象] [附加部分]");
            return;
        }
        
        // 查找规则
        RuleData rule = findRuleByNameOrId(args[2]);
        if (rule == null) {
            sender.sendMessage("§c规则 " + args[2] + " 不存在！");
            return;
        }
        
        // 构建规则字符串
        StringBuilder ruleString = new StringBuilder();
        for (int i = 3; i < args.length; i++) {
            ruleString.append(args[i]).append(" ");
        }
        String ruleStr = ruleString.toString().trim();
        
        // 解析规则
        JsonObject parsedRule = parseRule(ruleStr);
        
        // 更新规则
        rule.setPlayerObject(ruleStr); // 保存原始规则字符串
        rule.setBlueprintObject(ruleStr); // 保存原始规则字符串
        
        // 显示解析结果
        sender.sendMessage("§a成功更新规则: " + rule.getDisplayName());
        sender.sendMessage("§6规则解析结果:");
        
        JsonArray players = parsedRule.getAsJsonArray("player");
        JsonArray blueprints = parsedRule.getAsJsonArray("blueprint");
        
        if (players.size() > 0) {
            sender.sendMessage("§6玩家: §f" + players.toString());
        }
        if (blueprints.size() > 0) {
            sender.sendMessage("§6蓝图: §f" + blueprints.toString());
        }
        
        saveRules();
        
        // 更新内存映射
        updateMemoryMappings();
    }

    // 基于玩家的触发器映射
    private final Map<String, Map<String, List<String>>> playerTriggerMappings = new HashMap<>(); // 玩家 -> 触发器 -> 蓝图列表

    // 更新内存映射
    private void updateMemoryMappings() {
        // 清理现有映射
        eventMappings.clear();
        playerTriggerMappings.clear();
        
        // 按照首字母顺序排序规则
        List<RuleData> sortedRules = new ArrayList<>(rules.values());
        sortedRules.sort((r1, r2) -> {
            String name1 = r1.getDisplayName();
            String name2 = r2.getDisplayName();
            return name1.compareToIgnoreCase(name2);
        });
        
        // 根据规则重新构建映射
        for (RuleData rule : sortedRules) {
            String ruleStr = rule.getPlayerObject();
            JsonObject parsedRule = parseRule(ruleStr);
            
            JsonArray players = parsedRule.getAsJsonArray("player");
            JsonArray blueprintsArray = parsedRule.getAsJsonArray("blueprint");
            
            // 处理每个蓝图，提取触发器
            for (JsonElement blueprintElement : blueprintsArray) {
                String blueprintName = blueprintElement.getAsString();
                if (blueprints.containsKey(blueprintName)) {
                    BlueprintData blueprint = blueprints.get(blueprintName);
                    // 提取蓝图中的触发器
                    JsonObject root = null;
                    try {
                        root = JsonParser.parseString(blueprint.getBlueprintData()).getAsJsonObject();
                        if (root.has("execution")) {
                            JsonArray executionNodes = root.getAsJsonArray("execution");
                            for (JsonElement nodeElement : executionNodes) {
                                JsonObject node = nodeElement.getAsJsonObject();
                                String nodeType = node.get("type").getAsString();
                                
                                // 检查是否是事件触发器节点（通常以 mgmc:on_ 开头）
                                if (nodeType.startsWith("mgmc:on_")) {
                                    // 更新事件到蓝图的映射
                                    List<String> blueprintNames = eventMappings.computeIfAbsent(nodeType, k -> new ArrayList<>());
                                    if (!blueprintNames.contains(blueprintName)) {
                                        blueprintNames.add(blueprintName);
                                    }
                                    
                                    // 更新基于玩家的触发器映射
                                    for (JsonElement playerElement : players) {
                                        String playerName = playerElement.getAsString();
                                        Map<String, List<String>> triggerMap = playerTriggerMappings.computeIfAbsent(playerName, k -> new HashMap<>());
                                        List<String> bpList = triggerMap.computeIfAbsent(nodeType, k -> new ArrayList<>());
                                        if (!bpList.contains(blueprintName)) {
                                            bpList.add(blueprintName);
                                        }
                                    }
                                }
                            }
                        }
                    } catch (Exception e) {
                        debugLog("提取蓝图触发器失败: " + blueprintName, e);
                    }
                }
            }
        }
    }

    private int getNextAvailableRuleId() {
        int candidateId = lastRuleId + 1;
        while (rules.containsKey(candidateId)) {
            candidateId++;
        }
        return candidateId;
    }

    private RuleData findRuleByNameOrId(String nameOrId) {
        // 首先检查是否以"#"开头，如果是，尝试匹配规则序号
        if (nameOrId.startsWith("#")) {
            try {
                int id = Integer.parseInt(nameOrId.substring(1));
                if (rules.containsKey(id)) {
                    return rules.get(id);
                }
            } catch (NumberFormatException e) {
                // 如果#后面不是数字，继续按普通名称查找
            }
        }
        
        // 尝试按普通名称查找
        for (RuleData rule : rules.values()) {
            if (rule.getName() != null && rule.getName().equals(nameOrId)) {
                return rule;
            }
        }
        return null;
    }
    
    /**
     * 根据名称或编号查找蓝图分组
     */
    private String findBlueprintGroupByNameOrId(String nameOrId) {
        // 首先检查是否以"#b"开头，如果是，尝试匹配蓝图分组编号
        if (nameOrId.startsWith("#b")) {
            try {
                int id = Integer.parseInt(nameOrId.substring(2));
                GroupData group = blueprintGroups.get(id);
                if (group != null) {
                    return group.getName();
                }
            } catch (NumberFormatException e) {
                // 如果#b后面不是数字，继续按普通名称查找
            }
        }
        
        // 尝试按普通名称查找
        for (GroupData group : blueprintGroups.values()) {
            if (group.getName().equals(nameOrId)) {
                return group.getName();
            }
        }
        
        return null;
    }
    
    /**
     * 根据名称或编号查找玩家分组
     */
    private String findPlayerGroupByNameOrId(String nameOrId) {
        // 首先检查是否以"#p"开头，如果是，尝试匹配玩家分组编号
        if (nameOrId.startsWith("#p")) {
            try {
                int id = Integer.parseInt(nameOrId.substring(2));
                GroupData group = playerGroups.get(id);
                if (group != null) {
                    return group.getName();
                }
            } catch (NumberFormatException e) {
                // 如果#p后面不是数字，继续按普通名称查找
            }
        }
        
        // 尝试按普通名称查找
        for (GroupData group : playerGroups.values()) {
            if (group.getName().equals(nameOrId)) {
                return group.getName();
            }
        }
        
        return null;
    }

    private boolean shouldExecuteBlueprint(String blueprintName, String triggerName) {
        // 如果没有规则，默认执行所有蓝图
        if (rules.isEmpty()) {
            return true;
        }
        
        // 检查是否有规则允许执行此蓝图
        for (RuleData rule : rules.values()) {
            if (isPlayerMatch(rule.getPlayerObject(), triggerName) && isBlueprintMatch(rule.getBlueprintObject(), blueprintName)) {
                return true;
            }
        }
        
        // 如果没有规则允许，默认不执行
        return false;
    }

    private boolean isPlayerMatch(String playerObject, String playerName) {
        // 如果玩家对象为空，默认匹配
        if (playerObject == null || playerObject.isEmpty()) {
            return true;
        }
        
        // 处理 #all 关键词
        if (playerObject.equals("#all")) {
            return true;
        }
        
        // 处理直接指定玩家名称
        if (playerObject.equals(playerName)) {
            return true;
        }
        
        // 这里可以添加更多复杂的玩家对象匹配逻辑
        // 例如处理 without、&、extra 等语法
        
        return false;
    }

    private boolean isBlueprintMatch(String blueprintObject, String blueprintName) {
        // 如果蓝图对象为空，默认匹配
        if (blueprintObject == null || blueprintObject.isEmpty()) {
            return true;
        }
        
        // 处理 #all 关键词
        if (blueprintObject.equals("#all")) {
            return true;
        }
        
        // 处理直接指定蓝图名称
        if (blueprintObject.equals(blueprintName)) {
            return true;
        }
        
        // 这里可以添加更多复杂的蓝图对象匹配逻辑
        // 例如处理 without、&、extra 等语法
        
        return false;
    }

    private void handleHelpCommand(CommandSender sender, String[] args) {
        // 构建命令路径
        StringBuilder commandPath = new StringBuilder("mgmc");
        
        // 从第三个参数开始构建命令路径
        for (int i = 1; i < args.length; i++) {
            commandPath.append(" ").append(args[i].toLowerCase());
        }
        
        String path = commandPath.toString();
        JsonObject helpMessage = getHelpMessage(path);
        
        // 如果找不到对应命令的帮助信息，尝试查找父命令的帮助信息
        if (helpMessage == null && args.length > 1) {
            // 构建父命令路径
            StringBuilder parentPath = new StringBuilder("mgmc");
            for (int i = 1; i < args.length - 1; i++) {
                parentPath.append(" ").append(args[i].toLowerCase());
            }
            helpMessage = getHelpMessage(parentPath.toString());
        }
        
        // 如果仍然找不到帮助信息，显示主命令的帮助信息
        if (helpMessage == null) {
            helpMessage = getHelpMessage("mgmc");
        }
        
        // 显示帮助信息
        displayHelpMessage(sender, helpMessage, path);
    }

    private void displayHelpMessage(CommandSender sender, JsonObject helpMessage, String commandPath) {
        // 显示帮助信息头部
        sender.sendMessage("");
        sender.sendMessage("§6===MGMC-Paper 帮助信息===§f");
        sender.sendMessage("§6MGMC-Paper 插件版本：§f" + getPluginVersion() + "§f");
        sender.sendMessage("§6====================§f");
        
        if (helpMessage == null) {
            sender.sendMessage("§c未找到帮助信息");
            return;
        }
        
        // 显示用法
        if (helpMessage.has("usage")) {
            sender.sendMessage("§6用法：§f" + helpMessage.get("usage").getAsString());
        }
        
        // 显示作用
        sender.sendMessage("§6描述：§f");
        if (helpMessage.has("description")) {
            sender.sendMessage(helpMessage.get("description").getAsString());
        }
        
        // 显示子参数说明
        sender.sendMessage("§6子命令说明：§f");
        if (helpMessage.has("subcommands")) {
            JsonObject subcommands = helpMessage.getAsJsonObject("subcommands");
            for (Map.Entry<String, JsonElement> entry : subcommands.entrySet()) {
                String subcommand = entry.getKey();
                String description = entry.getValue().getAsString();
                sender.sendMessage("§f- " + subcommand + "：§6" + description);
            }
        } else {
            sender.sendMessage("§f无子命令");
        }
        
        // 显示帮助信息尾部
        sender.sendMessage("§6====================§f");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> completions = new ArrayList<>();
        
        // 检查是否是mgmc命令
        if (command.getName().equalsIgnoreCase("mgmc")) {
            // 如果是第一个参数，返回子命令选项
            if (args.length == 1) {
                completions.add("reload");
                completions.add("list");
                completions.add("menu");
                completions.add("rule");
                completions.add("group");
                completions.add("help");
                completions.add("test");
            } 
            // 处理rule命令的补全
            else if (args.length >= 2 && args[0].equalsIgnoreCase("rule")) {
                handleRuleTabComplete(sender, args, completions);
            }
            // 处理group命令的补全
            else if (args.length >= 2 && args[0].equalsIgnoreCase("group")) {
                handleGroupTabComplete(sender, args, completions);
            }
            // 处理help命令的补全
            else if (args.length >= 2 && args[0].equalsIgnoreCase("help")) {
                handleHelpTabComplete(sender, args, completions);
            }
        }
        
        return completions;
    }

    private void handleGroupTabComplete(CommandSender sender, String[] args, List<String> completions) {
        // 补全分组类型
        if (args.length == 2) {
            completions.add("blueprint");
            completions.add("player");
        }
        // 补全操作类型
        else if (args.length == 3) {
            completions.add("list");
            completions.add("create");
            completions.add("delete");
            completions.add("rename");
            completions.add("add");
            completions.add("remove");
            completions.add("view");
        }
        // 补全分组名称
        else if (args.length == 4) {
            String groupType = args[1].toLowerCase();
            String operation = args[2].toLowerCase();
            
            // 对于需要分组名称的操作
            if (operation.equals("delete") || operation.equals("rename") || operation.equals("add") || operation.equals("remove") || operation.equals("view")) {
                if (groupType.equals("blueprint")) {
                    // 蓝图分组
                    for (GroupData group : blueprintGroups.values()) {
                        completions.add(group.getName());
                    }
                } else if (groupType.equals("player")) {
                    // 玩家分组
                    for (GroupData group : playerGroups.values()) {
                        completions.add(group.getName());
                    }
                }
            }
        }
        // 补全新分组名称（rename操作）
        else if (args.length == 5 && args[2].equalsIgnoreCase("rename")) {
            // 可以补全任何名称，这里不做限制
        }
        // 补全成员名称（add/remove操作）
        else if (args.length == 5 && (args[2].equalsIgnoreCase("add") || args[2].equalsIgnoreCase("remove"))) {
            String groupType = args[1].toLowerCase();
            
            if (groupType.equals("blueprint")) {
                // 补全蓝图名称
                for (String blueprintName : blueprints.keySet()) {
                    completions.add(blueprintName);
                }
            } else if (groupType.equals("player")) {
                // 补全在线玩家名称
                for (org.bukkit.entity.Player player : Bukkit.getOnlinePlayers()) {
                    completions.add(player.getName());
                }
            }
        }
    }

    private void handleHelpTabComplete(CommandSender sender, String[] args, List<String> completions) {
        // 补全命令名称
        if (args.length == 2) {
            completions.add("reload");
            completions.add("list");
            completions.add("menu");
            completions.add("rule");
            completions.add("group");
            completions.add("test");
        }
        // 补全rule命令的子参数
        else if (args.length == 3 && args[1].equalsIgnoreCase("rule")) {
            completions.add("new");
            completions.add("delete");
            completions.add("rename");
            completions.add("list");
            completions.add("set");
        }
        // 补全group命令的子参数
        else if (args.length == 3 && args[1].equalsIgnoreCase("group")) {
            completions.add("blueprint");
            completions.add("player");
        }
        // 补全group blueprint命令的子参数
        else if (args.length == 4 && args[1].equalsIgnoreCase("group") && args[2].equalsIgnoreCase("blueprint")) {
            completions.add("list");
            completions.add("create");
            completions.add("delete");
            completions.add("rename");
            completions.add("add");
            completions.add("remove");
            completions.add("view");
        }
        // 补全group player命令的子参数
        else if (args.length == 4 && args[1].equalsIgnoreCase("group") && args[2].equalsIgnoreCase("player")) {
            completions.add("list");
            completions.add("create");
            completions.add("delete");
            completions.add("rename");
            completions.add("add");
            completions.add("remove");
            completions.add("view");
        }
    }

    private void handleRuleTabComplete(CommandSender sender, String[] args, List<String> completions) {
        // 补全操作类型
        if (args.length == 2) {
            completions.add("new");
            completions.add("delete");
            completions.add("rename");
            completions.add("list");
            completions.add("set");
        }
        // 补全规则名称（对于需要规则参数的操作）
        else if (args.length == 3 && (args[1].equalsIgnoreCase("delete") || args[1].equalsIgnoreCase("rename") || args[1].equalsIgnoreCase("set"))) {
            for (RuleData rule : rules.values()) {
                completions.add(rule.getDisplayName());
            }
        }
        // 补全玩家对象（对于set操作）
        else if (args.length == 4 && args[1].equalsIgnoreCase("set")) {
            // 提供一些常用的玩家对象关键词
            completions.add("#all");
            // 也可以添加在线玩家名称
            for (org.bukkit.entity.Player player : Bukkit.getOnlinePlayers()) {
                completions.add(player.getName());
            }
        }
        // 补全蓝图对象（对于set操作）
        else if (args.length == 5 && args[1].equalsIgnoreCase("set")) {
            // 提供一些常用的蓝图对象关键词
            completions.add("#all");
            // 也可以添加已加载的蓝图名称
            for (String blueprintName : blueprints.keySet()) {
                completions.add(blueprintName);
            }
        }
    }

    private void loadBlueprints() {
        String blueprintsDirName = getConfig().getString("blueprints-dir", "blueprints");
        File blueprintsDir = new File(getDataFolder(), blueprintsDirName);
        debugLog("开始加载蓝图，目录: " + blueprintsDir.getPath());
        
        if (!blueprintsDir.exists()) {
            debugLog("蓝图目录不存在，正在创建: " + blueprintsDir.getPath());
            blueprintsDir.mkdirs();
        }

        try {
            long count = Files.walk(blueprintsDir.toPath())
                    .filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".mgmcbp"))
                    .peek(path -> debugLog("发现蓝图文件: " + path.getFileName()))
                    .count();
            
            debugLog("找到 " + count + " 个蓝图文件");
            
            Files.walk(blueprintsDir.toPath())
                    .filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".mgmcbp"))
                    .forEach(this::loadBlueprintFile);
            
            // 保存提取的触发器映射
            saveTriggersMapping();
        } catch (IOException e) {
            getLogger().severe("加载蓝图失败: " + e.getMessage());
            debugLog("加载蓝图失败: " + e.getMessage(), e);
        }
    }

    private void saveTriggersMapping() {
        String mappingsFileName = getConfig().getString("mappings-file", "mappings.json");
        File mappingsFile = new File(getDataFolder(), mappingsFileName);
        
        // 如果映射文件不存在，或者我们从蓝图中提取了触发器，则保存映射
        if (!mappingsFile.exists() || !eventMappings.isEmpty()) {
            debugLog("保存触发器映射到文件: " + mappingsFile.getPath());
            
            try {
                JsonObject root = new JsonObject();
                JsonObject mappings = new JsonObject();
                
                // 将事件映射转换为 JSON
                for (Map.Entry<String, List<String>> entry : eventMappings.entrySet()) {
                    String eventType = entry.getKey();
                    List<String> blueprintNames = entry.getValue();
                    
                    JsonArray blueprintsArray = new JsonArray();
                    for (String blueprintName : blueprintNames) {
                        blueprintsArray.add(blueprintName);
                    }
                    
                    mappings.add(eventType, blueprintsArray);
                }
                
                root.add("mappings", mappings);
                
                // 写入文件
                Files.writeString(mappingsFile.toPath(), root.toString());
                debugLog("成功保存触发器映射，包含 " + eventMappings.size() + " 个事件映射");
            } catch (Exception e) {
                getLogger().warning("保存触发器映射失败: " + e.getMessage());
                debugLog("保存触发器映射失败: " + e.getMessage(), e);
            }
        }
    }

    private void loadGroups() {
        String groupsFileName = getConfig().getString("groups-file", "groups.json");
        File groupsFile = new File(getDataFolder(), groupsFileName);
        if (!groupsFile.exists()) {
            debugLog("分组文件不存在: " + groupsFile.getPath());
            return;
        }

        try {
            String content = Files.readString(groupsFile.toPath());
            JsonObject root = JsonParser.parseString(content).getAsJsonObject();
            
            // 加载最后分配的分组ID
            if (root.has("lastBlueprintGroupId")) {
                lastBlueprintGroupId = root.get("lastBlueprintGroupId").getAsInt();
            }
            if (root.has("lastPlayerGroupId")) {
                lastPlayerGroupId = root.get("lastPlayerGroupId").getAsInt();
            }
            
            // 加载蓝图分组
            if (root.has("blueprint_groups")) {
                JsonObject blueprintGroupsJson = root.getAsJsonObject("blueprint_groups");
                blueprintGroupsJson.entrySet().forEach(entry -> {
                    try {
                        int groupId = Integer.parseInt(entry.getKey());
                        JsonObject groupDataJson = entry.getValue().getAsJsonObject();
                        String groupName = groupDataJson.get("name").getAsString();
                        
                        GroupData groupData = new GroupData(groupName);
                        
                        // 加载成员列表
                        if (groupDataJson.has("member")) {
                            JsonArray membersArray = groupDataJson.getAsJsonArray("member");
                            membersArray.forEach(element -> groupData.getMembers().add(element.getAsString()));
                        }
                        
                        blueprintGroups.put(groupId, groupData);
                        debugLog("已加载蓝图分组 " + groupName + " (ID: " + groupId + ")，包含 " + groupData.getMembers().size() + " 个蓝图");
                    } catch (NumberFormatException e) {
                        debugLog("蓝图分组ID格式错误: " + entry.getKey());
                    } catch (Exception e) {
                        debugLog("加载蓝图分组失败: " + entry.getKey(), e);
                    }
                });
            }
            
            // 加载玩家分组
            if (root.has("player_groups")) {
                JsonObject playerGroupsJson = root.getAsJsonObject("player_groups");
                playerGroupsJson.entrySet().forEach(entry -> {
                    try {
                        int groupId = Integer.parseInt(entry.getKey());
                        JsonObject groupDataJson = entry.getValue().getAsJsonObject();
                        String groupName = groupDataJson.get("name").getAsString();
                        
                        GroupData groupData = new GroupData(groupName);
                        
                        // 加载成员列表
                        if (groupDataJson.has("member")) {
                            JsonArray membersArray = groupDataJson.getAsJsonArray("member");
                            membersArray.forEach(element -> groupData.getMembers().add(element.getAsString()));
                        }
                        
                        playerGroups.put(groupId, groupData);
                        debugLog("已加载玩家分组 " + groupName + " (ID: " + groupId + ")，包含 " + groupData.getMembers().size() + " 个玩家");
                    } catch (NumberFormatException e) {
                        debugLog("玩家分组ID格式错误: " + entry.getKey());
                    } catch (Exception e) {
                        debugLog("加载玩家分组失败: " + entry.getKey(), e);
                    }
                });
            }
        } catch (Exception e) {
            getLogger().warning("加载分组失败: " + e.getMessage());
            debugLog("加载分组失败: " + e.getMessage(), e);
        }
    }

    private void saveGroups() {
        String groupsFileName = getConfig().getString("groups-file", "groups.json");
        File groupsFile = new File(getDataFolder(), groupsFileName);
        
        debugLog("保存分组数据到文件: " + groupsFile.getPath());
        
        try {
            JsonObject root = new JsonObject();
            
            // 保存最后分配的分组ID
            root.addProperty("lastBlueprintGroupId", lastBlueprintGroupId);
            root.addProperty("lastPlayerGroupId", lastPlayerGroupId);
            
            // 保存蓝图分组
            JsonObject blueprintGroupsJson = new JsonObject();
            for (Map.Entry<Integer, GroupData> entry : blueprintGroups.entrySet()) {
                int groupId = entry.getKey();
                GroupData groupData = entry.getValue();
                
                JsonObject groupDataJson = new JsonObject();
                groupDataJson.addProperty("name", groupData.getName());
                
                // 保存成员列表
                JsonArray membersArray = new JsonArray();
                for (String member : groupData.getMembers()) {
                    membersArray.add(member);
                }
                groupDataJson.add("member", membersArray);
                
                blueprintGroupsJson.add(String.valueOf(groupId), groupDataJson);
            }
            root.add("blueprint_groups", blueprintGroupsJson);
            
            // 保存玩家分组
            JsonObject playerGroupsJson = new JsonObject();
            for (Map.Entry<Integer, GroupData> entry : playerGroups.entrySet()) {
                int groupId = entry.getKey();
                GroupData groupData = entry.getValue();
                
                JsonObject groupDataJson = new JsonObject();
                groupDataJson.addProperty("name", groupData.getName());
                
                // 保存成员列表
                JsonArray membersArray = new JsonArray();
                for (String member : groupData.getMembers()) {
                    membersArray.add(member);
                }
                groupDataJson.add("member", membersArray);
                
                playerGroupsJson.add(String.valueOf(groupId), groupDataJson);
            }
            root.add("player_groups", playerGroupsJson);
            
            // 写入文件
            Files.writeString(groupsFile.toPath(), root.toString());
            debugLog("成功保存分组数据，包含 " + blueprintGroups.size() + " 个蓝图分组和 " + playerGroups.size() + " 个玩家分组");
        } catch (Exception e) {
            getLogger().warning("保存分组失败: " + e.getMessage());
            debugLog("保存分组失败: " + e.getMessage(), e);
        }
    }

    private void loadRules() {
        String rulesFileName = getConfig().getString("rules-file", "rules.json");
        File rulesFile = new File(getDataFolder(), rulesFileName);
        if (!rulesFile.exists()) {
            debugLog("规则文件不存在: " + rulesFile.getPath());
            return;
        }

        try {
            String content = Files.readString(rulesFile.toPath());
            JsonObject root = JsonParser.parseString(content).getAsJsonObject();
            
            // 加载最后分配的规则ID
            if (root.has("lastRuleId")) {
                lastRuleId = root.get("lastRuleId").getAsInt();
            }
            
            // 清理现有规则
            rules.clear();
            
            // 加载规则
            if (root.has("rules")) {
                JsonObject rulesJson = root.getAsJsonObject("rules");
                rulesJson.entrySet().forEach(entry -> {
                    try {
                        int ruleId = Integer.parseInt(entry.getKey());
                        JsonObject ruleDataJson = entry.getValue().getAsJsonObject();
                        
                        String name = ruleDataJson.has("name") ? ruleDataJson.get("name").getAsString() : null;
                        String playerObject = ruleDataJson.has("playerObject") ? ruleDataJson.get("playerObject").getAsString() : "";
                        String blueprintObject = ruleDataJson.has("blueprintObject") ? ruleDataJson.get("blueprintObject").getAsString() : "";
                        
                        RuleData ruleData = new RuleData(ruleId, name, playerObject, blueprintObject);
                        rules.put(ruleId, ruleData);
                        debugLog("已加载规则: " + ruleData.getDisplayName());
                    } catch (NumberFormatException e) {
                        debugLog("规则ID格式错误: " + entry.getKey());
                    }
                });
            }
            
            // 加载规则后更新内存映射
            updateMemoryMappings();
        } catch (Exception e) {
            getLogger().warning("加载规则失败: " + e.getMessage());
            debugLog("加载规则失败: " + e.getMessage(), e);
        }
    }

    private void saveRules() {
        String rulesFileName = getConfig().getString("rules-file", "rules.json");
        File rulesFile = new File(getDataFolder(), rulesFileName);
        
        debugLog("保存规则数据到文件: " + rulesFile.getPath());
        
        try {
            JsonObject root = new JsonObject();
            
            // 保存最后分配的规则ID
            root.addProperty("lastRuleId", lastRuleId);
            
            // 保存规则
            JsonObject rulesJson = new JsonObject();
            for (Map.Entry<Integer, RuleData> entry : rules.entrySet()) {
                int ruleId = entry.getKey();
                RuleData ruleData = entry.getValue();
                
                JsonObject ruleDataJson = new JsonObject();
                if (ruleData.getName() != null && !ruleData.getName().isEmpty()) {
                    ruleDataJson.addProperty("name", ruleData.getName());
                }
                ruleDataJson.addProperty("playerObject", ruleData.getPlayerObject());
                ruleDataJson.addProperty("blueprintObject", ruleData.getBlueprintObject());
                
                rulesJson.add(String.valueOf(ruleId), ruleDataJson);
            }
            root.add("rules", rulesJson);
            
            // 写入文件
            Files.writeString(rulesFile.toPath(), root.toString());
            debugLog("成功保存规则数据，包含 " + rules.size() + " 个规则");
        } catch (Exception e) {
            getLogger().warning("保存规则失败: " + e.getMessage());
            debugLog("保存规则失败: " + e.getMessage(), e);
        }
    }

    private static final String PLUGIN_VERSION = "1.0-SNAPSHOT";

    // 规则数据类
    private static class RuleData {
        private final int id;
        private String name;
        private String playerObject;
        private String blueprintObject;

        public RuleData(int id, String name, String playerObject, String blueprintObject) {
            this.id = id;
            this.name = name;
            this.playerObject = playerObject;
            this.blueprintObject = blueprintObject;
        }

        public int getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getPlayerObject() {
            return playerObject;
        }

        public void setPlayerObject(String playerObject) {
            this.playerObject = playerObject;
        }

        public String getBlueprintObject() {
            return blueprintObject;
        }

        public void setBlueprintObject(String blueprintObject) {
            this.blueprintObject = blueprintObject;
        }

        public String getDisplayName() {
            return name != null && !name.isEmpty() ? name : String.valueOf(id);
        }
    }

    private void loadHelpMessages() {
        try {
            // 确保插件文件夹中的语言文件目录存在
            File messagesDir = new File(getDataFolder(), "messages/zh-cn");
            if (!messagesDir.exists()) {
                messagesDir.mkdirs();
            }
            
            // 插件文件夹中的语言文件路径
            File helpFile = new File(messagesDir, "help.json");
            
            // 如果插件文件夹中没有语言文件，则从资源文件中复制默认的
            if (!helpFile.exists()) {
                debugLog("插件文件夹中没有帮助信息文件，正在从资源文件复制默认文件");
                
                // 从资源文件中读取
                java.io.InputStream inputStream = getClass().getResourceAsStream("/messages/zh-cn/help.json");
                if (inputStream == null) {
                    debugLog("资源文件中的帮助信息文件不存在");
                    return;
                }
                
                // 写入到插件文件夹
                java.io.FileOutputStream outputStream = new java.io.FileOutputStream(helpFile);
                byte[] buffer = new byte[1024];
                int length;
                while ((length = inputStream.read(buffer)) > 0) {
                    outputStream.write(buffer, 0, length);
                }
                inputStream.close();
                outputStream.close();
                
                debugLog("成功复制默认帮助信息文件到插件文件夹");
            }
            
            // 从插件文件夹中读取帮助信息
            String content = Files.readString(helpFile.toPath(), java.nio.charset.StandardCharsets.UTF_8);
            
            // 解析JSON
            helpMessages = JsonParser.parseString(content).getAsJsonObject();
            debugLog("成功从插件文件夹加载帮助信息");
        } catch (Exception e) {
            getLogger().warning("加载帮助信息失败: " + e.getMessage());
            debugLog("加载帮助信息失败: " + e.getMessage(), e);
            helpMessages = null;
        }
    }

    private JsonObject getHelpMessage(String commandPath) {
        if (helpMessages == null) {
            return null;
        }
        
        JsonObject commands = helpMessages.getAsJsonObject("commands");
        if (commands == null) {
            return null;
        }
        
        return commands.getAsJsonObject(commandPath);
    }

    private String getPluginVersion() {
        return PLUGIN_VERSION;
    }

    private void loadBlueprintFile(Path path) {
        // 验证文件名
        String fileName = path.getFileName().toString();
        debugLog("开始加载蓝图文件: " + fileName);
        
        // 验证并处理文件名
        String validatedFileName = validateBlueprintFileName(fileName);
        if (validatedFileName == null) {
            getLogger().warning("跳过加载蓝图文件: " + fileName + "，因为文件名不符合规范");
            return;
        }
        
        try {
            String content = Files.readString(path);
            JsonObject root = JsonParser.parseString(content).getAsJsonObject();
            
            String blueprintName = root.get("blueprint_name").getAsString();
            
            // 去除可能包含的.json扩展名（不区分大小写）
            blueprintName = blueprintName.trim();
            if (blueprintName.toLowerCase().endsWith(".json")) {
                blueprintName = blueprintName.substring(0, blueprintName.length() - 5);
            }
            
            // 验证蓝图名称是否符合规范
            if (!isValidName(blueprintName)) {
                getLogger().warning("跳过加载蓝图文件: " + fileName + "，因为蓝图名称不符合规范: " + blueprintName);
                return;
            }
            
            String blueprintData = root.get("blueprint_data").getAsString();
            
            BlueprintData data = new BlueprintData(blueprintName, blueprintData);
            blueprints.put(blueprintName, data);
            
            // 提取蓝图中的触发器信息
            extractTriggersFromBlueprint(blueprintName, blueprintData);
            
            getLogger().info("已加载蓝图: " + blueprintName);
            debugLog("成功加载蓝图: " + blueprintName + "，路径: " + path);
        } catch (Exception e) {
            getLogger().warning("加载蓝图文件失败 " + fileName + ": " + e.getMessage());
            debugLog("加载蓝图文件失败 " + fileName + ": " + e.getMessage(), e);
        }
    }

    private void extractTriggersFromBlueprint(String blueprintName, String blueprintData) {
        debugLog("开始提取蓝图 " + blueprintName + " 中的触发器信息");
        try {
            JsonObject root = JsonParser.parseString(blueprintData).getAsJsonObject();
            if (!root.has("execution")) {
                debugLog("蓝图 " + blueprintName + " 没有 execution 节点，无法提取触发器");
                return;
            }
            
            JsonArray executionNodes = root.getAsJsonArray("execution");
            for (int i = 0; i < executionNodes.size(); i++) {
                JsonObject node = executionNodes.get(i).getAsJsonObject();
                String nodeType = node.get("type").getAsString();
                
                // 检查是否是事件触发器节点（通常以 mgmc:on_ 开头）
                if (nodeType.startsWith("mgmc:on_")) {
                    debugLog("发现触发器: " + nodeType + " 在蓝图 " + blueprintName + " 中");
                    
                    // 将触发器添加到映射中
                    List<String> blueprintNames = eventMappings.computeIfAbsent(nodeType, k -> new ArrayList<>());
                    if (!blueprintNames.contains(blueprintName)) {
                        blueprintNames.add(blueprintName);
                        debugLog("已将蓝图 " + blueprintName + " 映射到事件 " + nodeType);
                    }
                }
            }
        } catch (Exception e) {
            debugLog("提取蓝图 " + blueprintName + " 中的触发器信息失败: " + e.getMessage(), e);
        }
    }

    private void loadMappings() {
        String mappingsFileName = getConfig().getString("mappings-file", "mappings.json");
        File mappingsFile = new File(getDataFolder(), mappingsFileName);
        if (!mappingsFile.exists()) {
            debugLog("映射文件不存在: " + mappingsFile.getPath());
            return;
        }

        try {
            String content = Files.readString(mappingsFile.toPath());
            JsonObject root = JsonParser.parseString(content).getAsJsonObject();
            
            JsonObject mappings = root.getAsJsonObject("mappings");
            mappings.entrySet().forEach(entry -> {
                String eventType = entry.getKey();
                JsonArray blueprintsArray = entry.getValue().getAsJsonArray();
                
                List<String> blueprintNames = new ArrayList<>();
                blueprintsArray.forEach(element -> blueprintNames.add(element.getAsString()));
                
                eventMappings.put(eventType, blueprintNames);
                debugLog("已映射事件 " + eventType + " 到蓝图: " + blueprintNames);
            });
        } catch (Exception e) {
            getLogger().warning("加载映射失败: " + e.getMessage());
            debugLog("加载映射失败: " + e.getMessage(), e);
        }
    }

    private void initDebugLogger() {
        try {
            File debugFile = new File(getDataFolder(), "debug.log");
            // 创建父目录（如果不存在）
            if (!debugFile.getParentFile().exists()) {
                debugFile.getParentFile().mkdirs();
            }
            // 创建新的调试日志文件，覆盖旧文件
            debugWriter = new java.io.PrintWriter(new java.io.FileWriter(debugFile, false));
            debugLog("调试日志已初始化，时间: " + new java.util.Date());
        } catch (Exception e) {
            getLogger().warning("初始化调试日志失败: " + e.getMessage());
            debugMode = false; // 禁用调试模式
        }
    }

    private void debugLog(String message) {
        if (debugMode && debugWriter != null) {
            String timestamp = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date());
            debugWriter.println("[" + timestamp + "] " + message);
            debugWriter.flush();
        }
    }

    private void debugLog(String message, Throwable throwable) {
        if (debugMode && debugWriter != null) {
            debugLog(message);
            throwable.printStackTrace(debugWriter);
            debugWriter.flush();
        }
    }

    // 命名规范验证函数
    private boolean isValidName(String name) {
        return name.matches("^[a-zA-Z0-9_]+$");
    }

    // 处理文件名空格替换
    private String processFileName(String fileName) {
        return fileName.replace(' ', '_');
    }

    // 验证并处理蓝图文件名
    private String validateBlueprintFileName(String fileName) {
        // 替换空格为下划线
        String processedName = processFileName(fileName);
        
        // 检查是否符合命名规范
        if (!isValidName(processedName.replace(".mgmcbp", ""))) {
            getLogger().warning("蓝图文件名不符合规范：" + fileName + "，将不加载此蓝图");
            return null;
        }
        
        return processedName;
    }

    // 规则解析函数
    private JsonObject parseRule(String ruleString) {
        JsonObject result = new JsonObject();
        JsonArray playerArray = new JsonArray();
        JsonArray blueprintArray = new JsonArray();
        
        try {
            // 按空格分割规则字符串
            String[] parts = ruleString.split("\\s+");
            
            // 解析玩家对象部分
            if (parts.length > 0) {
                String playerObject = parts[0];
                parseObject(playerObject, playerArray, "player");
            }
            
            // 解析蓝图对象部分
            if (parts.length > 1) {
                String blueprintObject = parts[1];
                parseObject(blueprintObject, blueprintArray, "blueprint");
            }
            
            // 解析附加部分
            if (parts.length > 2) {
                for (int i = 2; i < parts.length; i++) {
                    parseExtra(parts[i], playerArray, blueprintArray);
                }
            }
            
        } catch (Exception e) {
            getLogger().warning("解析规则失败: " + e.getMessage());
            debugLog("解析规则失败: " + e.getMessage(), e);
        }
        
        result.add("player", playerArray);
        result.add("blueprint", blueprintArray);
        return result;
    }

    // 解析对象部分（玩家或蓝图）
    private void parseObject(String objectString, JsonArray targetArray, String type) {
        // 按"&"分割成多个集合
        String[] sets = objectString.split("&");
        
        for (String set : sets) {
            // 解析集合名称和修饰符
            String setName = set;
            String withoutMod = null;
            
            // 检查是否有without修饰符
            if (set.contains("{without[")) {
                int startIdx = set.indexOf("{without[");
                int endIdx = set.indexOf("]}", startIdx);
                if (endIdx > startIdx) {
                    setName = set.substring(0, startIdx);
                    withoutMod = set.substring(startIdx + 9, endIdx);
                }
            }
            
            // 处理集合
            if (setName.equals("#all")) {
                // #all 关键词，添加所有成员
                if (type.equals("player")) {
                    // 对于玩家，#all 表示所有在线玩家
                    for (org.bukkit.entity.Player player : Bukkit.getOnlinePlayers()) {
                        addUniqueElement(targetArray, player.getName());
                    }
                } else if (type.equals("blueprint")) {
                    // 对于蓝图，#all 表示所有已加载的蓝图
                    for (String blueprintName : blueprints.keySet()) {
                        addUniqueElement(targetArray, blueprintName);
                    }
                }
            } else if (setName.startsWith("#b")) {
                // 处理蓝图分组编号 #b 加数字
                try {
                    int groupId = Integer.parseInt(setName.substring(2));
                    GroupData group = blueprintGroups.get(groupId);
                    if (group != null) {
                        List<String> members = group.getMembers();
                        for (String member : members) {
                            if (blueprints.containsKey(member)) {
                                addUniqueElement(targetArray, member);
                            } else {
                                getLogger().warning("蓝图不存在: " + member);
                            }
                        }
                    }
                } catch (NumberFormatException e) {
                    // 无效的编号，忽略
                }
            } else if (setName.startsWith("#p")) {
                // 处理玩家分组编号 #p 加数字
                try {
                    int groupId = Integer.parseInt(setName.substring(2));
                    GroupData group = playerGroups.get(groupId);
                    if (group != null) {
                        List<String> members = group.getMembers();
                        for (String member : members) {
                            addUniqueElement(targetArray, member);
                        }
                    }
                } catch (NumberFormatException e) {
                    // 无效的编号，忽略
                }
            } else if (setName.startsWith("#")) {
                // 处理其他编号集合
                try {
                    int id = Integer.parseInt(setName.substring(1));
                    // 这里可以根据ID查找对应的集合
                    // 暂时不实现，后续扩展
                } catch (NumberFormatException e) {
                    // 无效的编号，忽略
                }
            } else {
                // 处理普通集合名称
                if (type.equals("player")) {
                    // 检查是否是玩家分组
                    boolean foundGroup = false;
                    for (GroupData group : playerGroups.values()) {
                        if (group.getName().equals(setName)) {
                            List<String> members = group.getMembers();
                            for (String member : members) {
                                addUniqueElement(targetArray, member);
                            }
                            foundGroup = true;
                            break;
                        }
                    }
                    if (!foundGroup) {
                        // 尝试作为单个玩家名称处理
                        addUniqueElement(targetArray, setName);
                    }
                } else if (type.equals("blueprint")) {
                    // 检查是否是蓝图分组
                    boolean foundGroup = false;
                    for (GroupData group : blueprintGroups.values()) {
                        if (group.getName().equals(setName)) {
                            List<String> members = group.getMembers();
                            for (String member : members) {
                                if (blueprints.containsKey(member)) {
                                    addUniqueElement(targetArray, member);
                                } else {
                                    getLogger().warning("蓝图不存在: " + member);
                                }
                            }
                            foundGroup = true;
                            break;
                        }
                    }
                    if (!foundGroup) {
                        // 尝试作为单个蓝图名称处理
                        if (blueprints.containsKey(setName)) {
                            addUniqueElement(targetArray, setName);
                        } else {
                            getLogger().warning("蓝图不存在: " + setName);
                        }
                    }
                }
            }
            
            // 处理without修饰符
            if (withoutMod != null) {
                String[] excludeMembers = withoutMod.split(",");
                for (String excludeMember : excludeMembers) {
                    excludeMember = excludeMember.trim();
                    removeElement(targetArray, excludeMember);
                }
            }
        }
    }

    // 解析附加部分
    private void parseExtra(String extraString, JsonArray playerArray, JsonArray blueprintArray) {
        if (extraString.startsWith("extra[")) {
            int endIdx = extraString.indexOf("]");
            if (endIdx > 6) {
                String extraContent = extraString.substring(6, endIdx);
                String[] extraMembers = extraContent.split(",");
                
                for (String member : extraMembers) {
                    member = member.trim();
                    if (member.startsWith("player:")) {
                        String playerName = member.substring(7);
                        addUniqueElement(playerArray, playerName);
                    } else if (member.startsWith("blueprint:")) {
                        String blueprintName = member.substring(10);
                        if (blueprints.containsKey(blueprintName)) {
                            addUniqueElement(blueprintArray, blueprintName);
                        } else {
                            getLogger().warning("蓝图不存在: " + blueprintName);
                        }
                    }
                }
            }
        }
    }

    // 向数组添加唯一元素
    private void addUniqueElement(JsonArray array, String element) {
        for (JsonElement jsonElement : array) {
            if (jsonElement.getAsString().equals(element)) {
                return; // 元素已存在，跳过
            }
        }
        array.add(element);
    }

    // 从数组移除元素
    private void removeElement(JsonArray array, String element) {
        for (int i = 0; i < array.size(); i++) {
            if (array.get(i).getAsString().equals(element)) {
                array.remove(i);
                return;
            }
        }
    }

    // 性能测试函数
    private void testPerformance(CommandSender sender) {
        sender.sendMessage("§6开始性能测试...");
        
        // 测试规则解析性能
        long startTime = System.currentTimeMillis();
        String testRule = "#all #all extra[player:test1,blueprint:test2]";
        for (int i = 0; i < 1000; i++) {
            parseRule(testRule);
        }
        long parseTime = System.currentTimeMillis() - startTime;
        sender.sendMessage("§6规则解析性能: §f" + parseTime + "ms (1000次解析)");
        
        // 测试映射更新性能
        startTime = System.currentTimeMillis();
        updateMemoryMappings();
        long updateTime = System.currentTimeMillis() - startTime;
        sender.sendMessage("§6映射更新性能: §f" + updateTime + "ms");
        
        // 测试映射查询性能
        startTime = System.currentTimeMillis();
        for (int i = 0; i < 1000; i++) {
            String testPlayer = "test" + i;
            Map<String, List<String>> playerTriggers = playerTriggerMappings.get(testPlayer);
        }
        long queryTime = System.currentTimeMillis() - startTime;
        sender.sendMessage("§6映射查询性能: §f" + queryTime + "ms (1000次查询)");
        
        sender.sendMessage("§6性能测试完成！");
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        // 对于破坏方块事件，传递玩家作为触发实体，而不是方块
        // 这样杀死实体节点就会正确地杀死破坏方块的玩家
        triggerEvent("mgmc:on_break_block", event.getPlayer().getName(), event.getBlock().getLocation(), event.getPlayer());
    }

    @EventHandler
    public void onEntityDeath(EntityDeathEvent event) {
        triggerEvent("mgmc:on_entity_death", event.getEntity().getName(), event.getEntity().getLocation(), event.getEntity());
    }

    @EventHandler
    public void onEntityExplode(EntityExplodeEvent event) {
        triggerEvent("mgmc:on_explosion", "explosion", event.getLocation(), event.getEntity());
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        triggerEvent("mgmc:on_player_join", event.getPlayer().getName(), event.getPlayer().getLocation(), event.getPlayer());
    }

    private void triggerEvent(String eventType, String triggerName, org.bukkit.Location location, Object trigger) {
        debugLog("触发事件: " + eventType + "，触发者: " + triggerName + "，位置: " + location);
        
        // 检查是否有基于玩家的触发器映射
        Map<String, List<String>> playerTriggers = playerTriggerMappings.get(triggerName);
        if (playerTriggers != null) {
            List<String> blueprintNames = playerTriggers.get(eventType);
            if (blueprintNames != null && !blueprintNames.isEmpty()) {
                debugLog("玩家 " + triggerName + " 触发事件 " + eventType + "，映射到 " + blueprintNames.size() + " 个蓝图: " + blueprintNames);
                
                for (String blueprintName : blueprintNames) {
                    BlueprintData blueprint = blueprints.get(blueprintName);
                    if (blueprint != null) {
                        debugLog("执行蓝图: " + blueprintName + " 以响应事件: " + eventType);
                        executeBlueprint(blueprint, eventType, triggerName, location, trigger);
                    } else {
                        debugLog("蓝图不存在: " + blueprintName);
                    }
                }
                return;
            }
        }
        
        // 如果没有基于玩家的映射，检查全局事件映射
        List<String> blueprintNames = eventMappings.get(eventType);
        if (blueprintNames == null) {
            debugLog("没有蓝图映射到事件: " + eventType);
            return;
        }

        debugLog("事件 " + eventType + " 映射到 " + blueprintNames.size() + " 个蓝图: " + blueprintNames);
        
        for (String blueprintName : blueprintNames) {
            BlueprintData blueprint = blueprints.get(blueprintName);
            if (blueprint != null) {
                // 检查是否符合规则系统的要求
                if (shouldExecuteBlueprint(blueprintName, triggerName)) {
                    debugLog("执行蓝图: " + blueprintName + " 以响应事件: " + eventType);
                    executeBlueprint(blueprint, eventType, triggerName, location, trigger);
                } else {
                    debugLog("蓝图不符合规则要求，跳过执行: " + blueprintName);
                }
            } else {
                debugLog("蓝图不存在: " + blueprintName);
            }
        }
    }

    private void executeBlueprint(BlueprintData blueprint, String eventType, String triggerName, org.bukkit.Location location, Object trigger) {
        debugLog("开始执行蓝图: " + blueprint.getBlueprintName() + "，事件: " + eventType);
        
        try {
            JsonObject root = JsonParser.parseString(blueprint.getBlueprintData()).getAsJsonObject();
            if (!root.has("execution")) {
                debugLog("蓝图 " + blueprint.getBlueprintName() + " 没有 execution 节点");
                return;
            }
            
            JsonArray executionNodes = root.getAsJsonArray("execution");
            debugLog("蓝图 " + blueprint.getBlueprintName() + " 包含 " + executionNodes.size() + " 个执行节点");
            
            // 查找事件触发节点
            for (int i = 0; i < executionNodes.size(); i++) {
                JsonObject node = executionNodes.get(i).getAsJsonObject();
                String nodeType = node.get("type").getAsString();
                debugLog("检查节点 " + i + ": " + nodeType);
                
                if (nodeType.equals(eventType)) {
                    debugLog("找到匹配的事件节点: " + nodeType);
                    // 执行节点逻辑
                    executeNode(blueprint, node, trigger, location);
                }
            }
        } catch (Exception e) {
            getLogger().warning("执行蓝图失败 " + blueprint.getBlueprintName() + ": " + e.getMessage());
            debugLog("执行蓝图失败 " + blueprint.getBlueprintName() + ": " + e.getMessage(), e);
        }
    }

    private boolean executeNode(BlueprintData blueprint, JsonObject node, Object trigger, org.bukkit.Location location) {
        String nodeType = node.get("type").getAsString();
        debugLog("执行节点类型: " + nodeType);
        
        // 处理事件节点，触发连接的输出节点
        if (nodeType.startsWith("mgmc:on_")) {
            return handleEventNode(blueprint, node, trigger, location);
        }
        
        switch (nodeType) {
            case "mgmc:explosion":
                handleExplosionNode(node, location);
                // 处理爆炸节点的输出连接
                return handleNodeOutputs(blueprint, node, trigger, location);
            case "mgmc:kill_entity":
                handleKillEntityNode(node, trigger);
                // 处理杀死实体节点的输出连接
                return handleNodeOutputs(blueprint, node, trigger, location);
            case "mgmc:print_chat":
                handlePrintChatNode(node, trigger);
                // 处理聊天输出节点的输出连接
                return handleNodeOutputs(blueprint, node, trigger, location);
            // 添加更多节点类型的处理
            default:
                getLogger().info("未处理的节点类型: " + nodeType);
                debugLog("未处理的节点类型: " + nodeType);
                return true;
        }
    }
    
    /**
     * 处理节点的输出连接
     */
    private boolean handleNodeOutputs(BlueprintData blueprint, JsonObject node, Object trigger, org.bukkit.Location location) {
        // 检查节点是否有exec输出连接
        if (node.has("outputs")) {
            JsonObject outputs = node.getAsJsonObject("outputs");
            if (outputs.has("exec")) {
                JsonArray execOutputs = outputs.getAsJsonArray("exec");
                debugLog("节点有 " + execOutputs.size() + " 个exec输出连接");
                
                // 存储所有连接的节点
                java.util.List<JsonObject> connectedNodes = new java.util.ArrayList<>();
                for (JsonElement output : execOutputs) {
                    connectedNodes.add(output.getAsJsonObject());
                }
                
                // 依次执行所有连接的节点
                for (int i = 0; i < connectedNodes.size(); i++) {
                    JsonObject target = connectedNodes.get(i);
                    String targetNodeId = target.get("nodeId").getAsString();
                    String targetSocket = target.get("socket").getAsString();
                    
                    debugLog("执行第 " + (i + 1) + " 个连接节点: " + targetNodeId + "，插座: " + targetSocket);
                    
                    // 查找并执行目标节点
                    boolean completed = executeTargetNode(blueprint, targetNodeId, targetSocket, trigger, location);
                    if (!completed) {
                        debugLog("执行连接节点失败: " + targetNodeId);
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private boolean handleEventNode(BlueprintData blueprint, JsonObject node, Object trigger, org.bukkit.Location location) {
        debugLog("处理事件节点: " + node.get("type").getAsString());
        
        // 触发事件节点的输出
        if (node.has("outputs")) {
            JsonObject outputs = node.getAsJsonObject("outputs");
            
            // 只处理exec输出连接，因为其他输出连接（如xyz和entity）是用于传递参数的
            // 在MGMC模组中，只有exec输出连接会触发执行，其他输出连接用于参数传递
            if (outputs.has("exec")) {
                JsonArray execOutputs = outputs.getAsJsonArray("exec");
                debugLog("事件节点有 " + execOutputs.size() + " 个exec输出连接");
                
                // 存储所有连接的节点
                java.util.List<JsonObject> connectedNodes = new java.util.ArrayList<>();
                for (JsonElement output : execOutputs) {
                    connectedNodes.add(output.getAsJsonObject());
                }
                
                // 依次执行所有连接的节点
                for (int i = 0; i < connectedNodes.size(); i++) {
                    JsonObject target = connectedNodes.get(i);
                    String targetNodeId = target.get("nodeId").getAsString();
                    String targetSocket = target.get("socket").getAsString();
                    
                    debugLog("执行第 " + (i + 1) + " 个连接节点: " + targetNodeId + "，插座: " + targetSocket);
                    
                    // 查找并执行目标节点
                    boolean completed = executeTargetNode(blueprint, targetNodeId, targetSocket, trigger, location);
                    if (!completed) {
                        debugLog("执行连接节点失败: " + targetNodeId);
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private boolean executeTargetNode(BlueprintData blueprint, String targetNodeId, String targetSocket, Object trigger, org.bukkit.Location location) {
        // 只在当前蓝图中查找目标节点
        try {
            JsonObject root = JsonParser.parseString(blueprint.getBlueprintData()).getAsJsonObject();
            if (root.has("execution")) {
                JsonArray executionNodes = root.getAsJsonArray("execution");
                
                for (JsonElement nodeElement : executionNodes) {
                    JsonObject node = nodeElement.getAsJsonObject();
                    if (node.has("id") && node.get("id").getAsString().equals(targetNodeId)) {
                        debugLog("找到目标节点: " + targetNodeId + "，类型: " + node.get("type").getAsString() + "，插座: " + targetSocket + "，蓝图: " + blueprint.getBlueprintName());
                        
                        // 调用executeNode方法执行节点逻辑，包括处理输出连接
                        boolean completed = executeNode(blueprint, node, trigger, location);
                        if (!completed) {
                            debugLog("执行目标节点失败: " + targetNodeId);
                            return false;
                        }
                        
                        return true;
                    }
                }
            }
        } catch (Exception e) {
            debugLog("查找目标节点时出错: " + e.getMessage(), e);
        }
        
        debugLog("在蓝图 " + blueprint.getBlueprintName() + " 中未找到目标节点: " + targetNodeId);
        return false;
    }

    private void handleExplosionNode(JsonObject node, org.bukkit.Location location) {
        debugLog("处理爆炸节点，位置: " + location);
        
        // 获取爆炸半径
        double radius = 3.0; // 默认值
        
        JsonObject inputs = node.getAsJsonObject("inputs");
        if (inputs.has("radius")) {
            JsonObject radiusInput = inputs.getAsJsonObject("radius");
            if (radiusInput.get("type").getAsString().equals("value")) {
                radius = Double.parseDouble(radiusInput.get("value").getAsString());
                debugLog("从节点输入获取爆炸半径: " + radius);
            } else {
                debugLog("半径输入类型不是 value，使用默认值: " + radius);
            }
        } else {
            debugLog("节点没有 radius 输入，使用默认值: " + radius);
        }
        
        // 创建爆炸
        location.getWorld().createExplosion(location, (float) radius);
        getLogger().info("在 " + location + " 创建了半径为 " + radius + " 的爆炸");
        debugLog("在 " + location + " 创建了半径为 " + radius + " 的爆炸");
    }

    private void handleKillEntityNode(JsonObject node, Object trigger) {
        debugLog("处理杀死实体节点，触发者: " + trigger + "，类型: " + (trigger != null ? trigger.getClass().getName() : "null"));
        
        // 确保触发者是LivingEntity类型
        if (trigger instanceof org.bukkit.entity.LivingEntity) {
            // 在Bukkit API中，使用setHealth(0)来杀死实体，这是最直接的方法
            // 与MGMC模组中的entity.kill()方法效果相同
            org.bukkit.entity.LivingEntity livingEntity = (org.bukkit.entity.LivingEntity) trigger;
            livingEntity.setHealth(0.0); // 设置生命值为0，直接杀死实体
            getLogger().info("杀死了实体: " + trigger);
            debugLog("杀死了实体: " + trigger);
        } else {
            // 如果trigger不是LivingEntity，尝试获取最后一个破坏方块的玩家
            // 对于block_break事件，我们应该确保杀死的是破坏方块的玩家
            debugLog("触发者不是 LivingEntity 类型，无法杀死: " + (trigger != null ? trigger.getClass().getName() : "null"));
            debugLog("对于block_break事件，应该杀死的是破坏方块的玩家");
        }
    }

    private void handlePrintChatNode(JsonObject node, Object trigger) {
        debugLog("处理聊天输出节点，触发者: " + trigger);
        
        // 从节点输入中获取消息内容
        String message = "";
        if (node.has("inputs")) {
            JsonObject inputs = node.getAsJsonObject("inputs");
            if (inputs.has("message")) {
                JsonObject messageInput = inputs.getAsJsonObject("message");
                if (messageInput.has("value")) {
                    message = messageInput.get("value").getAsString();
                }
            }
        }
        
        debugLog("聊天输出消息: " + message);
        
        // 根据触发实体类型发送消息
        if (trigger instanceof org.bukkit.entity.Player) {
            // 如果触发实体是玩家，只发送给该玩家
            org.bukkit.entity.Player player = (org.bukkit.entity.Player) trigger;
            player.sendMessage(message);
            debugLog("向玩家发送消息: " + player.getName() + " -> " + message);
        } else {
            // 如果触发实体不是玩家，广播给所有玩家
            org.bukkit.Bukkit.broadcastMessage(message);
            debugLog("广播消息给所有玩家: " + message);
        }
    }

    // 蓝图数据类
    private static class BlueprintData {
        private final String blueprintName;
        private final String blueprintData;
        private boolean enabled; // 蓝图启用状态

        public BlueprintData(String blueprintName, String blueprintData) {
            this.blueprintName = blueprintName;
            this.blueprintData = blueprintData;
            this.enabled = true; // 默认启用
        }

        public String getBlueprintName() {
            return blueprintName;
        }

        public String getBlueprintData() {
            return blueprintData;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }
}
