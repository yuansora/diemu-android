package com.hongguo.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 第二十八轮（统一设置页单一头像气泡菜单与账号入口）：
 *  - 「我的」页只留标题栏右上角一个圆形头像：未登录进叠幕登录页，已登录弹气泡菜单；
 *  - 不再有独立的「叠幕账号」列表行与短剧账号大卡片；
 *  - 短剧账号（红果 flavor 文案「红果账号」）退居 设置 → 源管理 的可选数据源行。
 */
class UnifiedAccountEntryTest {
    private fun src(path: String): String =
        listOf(File("src/main/java/com/hongguo/android/$path"), File("app/src/main/java/com/hongguo/android/$path"))
            .first { it.exists() }.readText()

    private val my by lazy { src("MyScreen.kt") }
    private val sources by lazy { src("plugin/SourceManagerScreen.kt") }
    private val main by lazy { src("MainActivity.kt") }
    private val auth by lazy { src("auth/DiemuAuth.kt") }

    @Test
    fun myScreenHasSingleTopBarAvatarAndNoStandaloneAccountRows() {
        assertTrue(my.contains("testTag(\"my_account_avatar\")"))
        assertTrue(my.contains("actions = {"))
        assertTrue(my.contains("onDiemuAuth()"))
        // 旧的独立入口与账号大卡片都从「我的」首页移除。
        assertFalse(my.contains("tag = \"my_diemu_auth\""))
        assertFalse(my.contains("title = \"叠幕账号\""))
        assertFalse(my.contains("my_account_card"))
        assertFalse(my.contains("RefinedAccountCard"))
    }

    @Test
    fun bubbleMenuMatchesReferenceClip() {
        // 录屏 t=08s / t=10s：设备管理 / 账号与安全 > / 分割线 / 红色退出登录。
        assertTrue(my.contains("text = \"设备管理\""))
        assertTrue(my.contains("text = \"账号与安全\""))
        assertTrue(my.contains("text = \"退出登录\""))
        assertTrue(my.contains("alert = true"))
        assertTrue(my.contains("DropdownGroupDivider()"))
        assertTrue(my.contains("OverlayListPopup("))
        assertTrue(my.contains("PopupPositionProvider.Align.TopEnd"))
        // 退出登录调用 DiemuAuth 的 signOut；删除账号走账号与安全二级确认。
        assertTrue(my.contains("authManager.signOut()"))
        assertTrue(my.contains("\"删除账号\""))
        assertTrue(my.contains("diemu_account_delete"))
        assertTrue(my.contains("requestAccountDeletion()"))
        assertTrue(auth.contains("fun requestAccountDeletion()"))
    }

    @Test
    fun dramaAccountMovesIntoSourceManagerAsOptionalDataSource() {
        assertTrue(sources.contains("testTag(\"source_hongguo_account\")"))
        assertFalse(sources.contains("可选数据源"))
        assertTrue(sources.contains("BrandText.account"))
        assertTrue(sources.contains("onOpenHongguoAccount"))
        assertTrue(sources.contains("hongguoAccountSignedIn"))
        // 「我的」的短剧账号卡片已经不在；账号功能本身保留（MainActivity 把状态传给源管理）。
        assertTrue(main.contains("hongguoAccountName ="))
        assertTrue(main.contains("onOpenHongguoAccount = { model.openAccountSection(AccountSection.FAVORITES) }"))
        assertTrue(main.contains("AppTab.MINE -> MyScreen(state, model, updateModel, onDiemuAuth = model::openDiemuAuth)"))
    }
}
