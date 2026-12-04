<template>
  <el-sub-menu
    v-if="menu.children && menu.children.length > 0"
    :index="menu.path || String(menu.menuId)"
    popper-class="sidebar-popper-menu"
  >
    <template #title>
      <el-icon><component :is="menu.icon || 'Menu'" /></el-icon>
      <span>{{ menu.menuName }}</span>
    </template>
    <SidebarMenuItem
      v-for="sub in menu.children"
      :key="sub.menuId"
      :menu="sub"
    />
  </el-sub-menu>

  <el-menu-item v-else :index="menu.path || String(menu.menuId)">
    <el-icon><component :is="menu.icon || 'Document'" /></el-icon>
    <template #title>{{ menu.menuName }}</template>
  </el-menu-item>
</template>

<script setup>
defineOptions({
  name: 'SidebarMenuItem'
})

defineProps({
  menu: {
    type: Object,
    required: true
  }
})
</script>
