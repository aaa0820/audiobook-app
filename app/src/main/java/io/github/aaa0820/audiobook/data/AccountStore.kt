package io.github.aaa0820.audiobook.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

private val Context.accountStore by preferencesDataStore(name = "account")

/**
 * 假账号（本地自娱）：昵称/头像色可改，等级成长值按收听数据真算（见 Level.kt）。
 * 不联网、不登录、不上传；只存本机 DataStore。
 *
 * 第二阶段接真实历史后种子清零：新装用户从 0 成长值 LV1 童生起步，
 * 计数随真实收听累加（原型截图的 549/LV3 是 mock 演示数字）。
 */
data class AccountState(
    val nickname: String = "听书人",
    /** 头像底色（ARGB），编辑昵称时可换 */
    val avatarColor: Long = 0xFF46536E,
    val finishedEpisodes: Int = 0,
    val finishedToday: Int = 0,
    val shelfAddedToday: Int = 0,
    val taskBonus: Int = 0,
    /** 今日已领取奖励的任务 id（防重复加成长值），跨天清空 */
    val claimedTaskIds: Set<String> = emptySet(),
    /** 上面三个「今日」计数所属日期（epochDay），跨天自动归零 */
    val dayEpoch: Long = LocalDate.now().toEpochDay(),
) {
    /** 跨天归零今日计数；同一天原样返回 */
    fun rolledToToday(today: Long = LocalDate.now().toEpochDay()): AccountState =
        if (dayEpoch == today) this else copy(
            finishedToday = 0,
            shelfAddedToday = 0,
            claimedTaskIds = emptySet(),
            dayEpoch = today,
        )
}

class AccountStore(private val context: Context) {
    private object Keys {
        val nickname = stringPreferencesKey("nickname")
        val avatarColor = longPreferencesKey("avatar_color")
        val finished = intPreferencesKey("finished_episodes")
        val finishedToday = intPreferencesKey("finished_today")
        val shelfAddedToday = intPreferencesKey("shelf_added_today")
        val taskBonus = intPreferencesKey("task_bonus")
        val claimed = stringSetPreferencesKey("claimed_tasks")
        val dayEpoch = longPreferencesKey("day_epoch")
    }

    val account: Flow<AccountState> = context.accountStore.data.map { p ->
        val seed = AccountState()
        AccountState(
            nickname = p[Keys.nickname] ?: seed.nickname,
            avatarColor = p[Keys.avatarColor] ?: seed.avatarColor,
            finishedEpisodes = p[Keys.finished] ?: seed.finishedEpisodes,
            finishedToday = p[Keys.finishedToday] ?: seed.finishedToday,
            shelfAddedToday = p[Keys.shelfAddedToday] ?: seed.shelfAddedToday,
            taskBonus = p[Keys.taskBonus] ?: seed.taskBonus,
            claimedTaskIds = p[Keys.claimed] ?: seed.claimedTaskIds,
            dayEpoch = p[Keys.dayEpoch] ?: seed.dayEpoch,
        ).rolledToToday()
    }

    suspend fun save(state: AccountState) {
        context.accountStore.edit { p ->
            p[Keys.nickname] = state.nickname
            p[Keys.avatarColor] = state.avatarColor
            p[Keys.finished] = state.finishedEpisodes
            p[Keys.finishedToday] = state.finishedToday
            p[Keys.shelfAddedToday] = state.shelfAddedToday
            p[Keys.taskBonus] = state.taskBonus
            p[Keys.claimed] = state.claimedTaskIds
            p[Keys.dayEpoch] = state.dayEpoch
        }
    }
}
