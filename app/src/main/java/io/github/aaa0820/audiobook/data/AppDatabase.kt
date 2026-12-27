package io.github.aaa0820.audiobook.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// 本地存储模型（第二阶段接真源）：
// 书架与进度按 sourceKey + bookUrl 关联源（key = Book.id = "$sourceKey|$bookUrl"），
// 源包本体存在 filesDir/sources/<内容hash>.yqp，一包多源共用同一文件。
// 历史按「书 + 天」一行：listenedSec 是当天该书实际收听秒数，
// 统计（今日/累计/连续/成长值）按行汇总，跨天不串账；
// 历史列表 UI 按书取 updatedAt 最新一行展示断点。

@Entity(tableName = "shelf")
data class ShelfEntity(
    @PrimaryKey val key: String, // "$sourceKey|$bookUrl" = Book.id
    val sourceKey: String,
    val bookUrl: String,
    val urlAsIs: Boolean,
    val title: String,
    val author: String,
    val narrator: String,
    val sourceName: String,
    val category: String,
    val coverUrl: String?,
    val coverColor: Long,
    val intro: String,
    val plays: String,
    val playsCount: Long,
    val rating: String,
    val updatedText: String,
    /** 标签以 \u0001 分隔存储 */
    val tags: String,
    val chapterCount: Int,
    val chapterIndex: Int,
    val chapterTitle: String,
    val durationSec: Int,
    val positionSec: Int,
    /** 全书进度 0..1（(已听集数+本集进度)/总集数） */
    val progress: Float,
    val updatedAt: Long,
)

@Entity(tableName = "history")
data class HistoryEntity(
    @PrimaryKey val key: String, // "$bookKey|$dayEpoch"
    val bookKey: String, // "$sourceKey|$bookUrl" = Book.id
    val dayEpoch: Long,
    val sourceKey: String,
    val bookUrl: String,
    val urlAsIs: Boolean,
    val title: String,
    val author: String,
    val narrator: String,
    val sourceName: String,
    val coverUrl: String?,
    val coverColor: Long,
    val chapterCount: Int,
    val chapterIndex: Int,
    val chapterTitle: String,
    val durationSec: Int,
    val positionSec: Int,
    /** 本集进度 0..1 */
    val progress: Float,
    /** 当天该书实际收听秒数（统计按此汇总） */
    val listenedSec: Int,
    val updatedAt: Long,
)

@Entity(tableName = "sources")
data class SourceEntity(
    @PrimaryKey val key: String, // "$pluginId/$moduleId"
    val pluginId: String,
    val moduleId: String,
    val name: String,
    val version: String,
    val author: String?,
    val runtime: String, // javascript / json
    val enabled: Boolean,
    /** 是否当前源（首页/搜索取书的源），持久化在此，重启恢复 */
    val isCurrent: Boolean,
    /** 包文件绝对路径 filesDir/sources/<hash>.yqp，多源共用 */
    val packagePath: String,
    /** JS 脚本在包内的路径（声明式为 null）；重启时由包重新 parse 也能重建，此处存一份备查/兜底 */
    val scriptPath: String?,
    /** yqp 时为 manifest 原文；musicfree 时为 Meta JSON（platform/version/author/…） */
    val manifestJson: String,
    /** yqp 时为 module 原文；musicfree 时为 userVariables JSON 数组 */
    val moduleJson: String,
    /** yqp（元气 .yqp）/ musicfree（MusicFree 插件 .js） */
    @ColumnInfo(defaultValue = "'yqp'")
    val format: String = "yqp",
    /** 能力标签，逗号分隔（搜索,播放,…），插件管理页展示 */
    @ColumnInfo(defaultValue = "''")
    val capabilities: String = "",
    val description: String? = null,
    /** 插件自带更新地址（MusicFree srcUrl）；订阅链接含密钥，绝不存这里（见 SourceData 加密区） */
    val srcUrl: String? = null,
    /** 脚本自动判定付费（调用 api.vsaa.cn，导入/恢复时扫描，只存标记不存密钥） */
    @ColumnInfo(defaultValue = "0")
    val autoPaid: Boolean = false,
    /** 手动付费标记：-1=自动判定 / 0=免费 / 1=付费（插件页可改，优先于自动） */
    @ColumnInfo(defaultValue = "-1")
    val paidOverride: Int = -1,
    /** 用户拖动排序（插件管理页长按拖动，越小越靠前）；聚合搜索/换源候选按此序 */
    @ColumnInfo(defaultValue = "0")
    val sortOrder: Int = 0,
    val installedAt: Long,
    val updatedAt: Long,
)

/** 自动识别的片头/片尾时长，按书缓存；识别失败不写行（下次播放再试） */
@Entity(tableName = "skip_cache")
data class SkipCacheEntity(
    @PrimaryKey val bookKey: String, // "$sourceKey|$bookUrl"
    val introSec: Int?,
    val outroSec: Int?,
    val confidence: Float,
    val episodesUsed: Int,
    val sourceChapterIndex: Int,
    val analyzedAt: Long,
    /** 用户 −1/+1 微调值（2026-12-27）：非空按用户值跳，复验不覆盖 */
    val userIntroSec: Int? = null,
    val userOutroSec: Int? = null,
)

@Dao
interface SkipCacheDao {
    @Query("SELECT * FROM skip_cache WHERE bookKey = :bookKey")
    suspend fun get(bookKey: String): SkipCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: SkipCacheEntity)

    @Query("DELETE FROM skip_cache WHERE bookKey = :bookKey")
    suspend fun delete(bookKey: String)
}

@Dao
interface ShelfDao {
    @Query("SELECT * FROM shelf ORDER BY updatedAt DESC")
    fun observeShelf(): Flow<List<ShelfEntity>>

    @Query("SELECT * FROM shelf WHERE key = :key")
    suspend fun get(key: String): ShelfEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ShelfEntity)

    @Query("DELETE FROM shelf WHERE key = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM shelf")
    suspend fun deleteAll()
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY updatedAt DESC")
    fun observeHistory(): Flow<List<HistoryEntity>>

    @Query("SELECT * FROM history WHERE key = :key")
    suspend fun get(key: String): HistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: HistoryEntity)

    @Query("DELETE FROM history")
    suspend fun deleteAll()

    @Query("DELETE FROM history WHERE bookKey = :bookKey")
    suspend fun deleteByBook(bookKey: String)
}

@Dao
interface SourceDao {
    @Query("SELECT * FROM sources ORDER BY sortOrder ASC, installedAt ASC")
    fun observeSources(): Flow<List<SourceEntity>>

    @Query("SELECT * FROM sources ORDER BY sortOrder ASC, installedAt ASC")
    suspend fun getAll(): List<SourceEntity>

    @Query("UPDATE sources SET sortOrder = :sortOrder WHERE key = :key")
    suspend fun setSortOrder(key: String, sortOrder: Int)

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM sources")
    suspend fun maxSortOrder(): Int

    @Query("SELECT * FROM sources WHERE key = :key")
    suspend fun get(key: String): SourceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(source: SourceEntity)

    @Query("UPDATE sources SET enabled = :enabled WHERE key = :key")
    suspend fun setEnabled(key: String, enabled: Boolean)

    @Query("UPDATE sources SET paidOverride = :paidOverride WHERE key = :key")
    suspend fun setPaidOverride(key: String, paidOverride: Int)

    @Query("UPDATE sources SET isCurrent = CASE WHEN key = :key THEN 1 ELSE 0 END")
    suspend fun setCurrent(key: String)

    @Query("SELECT COUNT(*) FROM sources WHERE packagePath = :packagePath")
    suspend fun countByPackage(packagePath: String): Int

    @Query("DELETE FROM sources WHERE key = :key")
    suspend fun delete(key: String)
}

@Database(
    entities = [
        ShelfEntity::class, HistoryEntity::class,
        SourceEntity::class, SkipCacheEntity::class,
    ],
    version = 7,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun shelfDao(): ShelfDao
    abstract fun historyDao(): HistoryDao
    abstract fun sourceDao(): SourceDao
    abstract fun skipCacheDao(): SkipCacheDao

    companion object {
        /** v3 -> v4：sources 加 MusicFree 字段，旧行默认 yqp */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE sources ADD COLUMN format TEXT NOT NULL DEFAULT 'yqp'",
                )
                db.execSQL(
                    "ALTER TABLE sources ADD COLUMN capabilities TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL("ALTER TABLE sources ADD COLUMN description TEXT")
                db.execSQL("ALTER TABLE sources ADD COLUMN srcUrl TEXT")
            }
        }

        /** v4 -> v5：sources 加付费标记（autoPaid/paidOverride），旧行自动判定待恢复扫描 */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE sources ADD COLUMN autoPaid INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE sources ADD COLUMN paidOverride INTEGER NOT NULL DEFAULT -1",
                )
            }
        }

        /** v5 -> v6：sources 加 sortOrder（插件拖动排序），按原 installedAt 顺序回填 */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE sources ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "UPDATE sources SET sortOrder = (" +
                        "SELECT COUNT(*) FROM sources AS s2 WHERE " +
                        "s2.installedAt < sources.installedAt OR " +
                        "(s2.installedAt = sources.installedAt AND s2.key < sources.key))",
                )
            }
        }

        /** v6 -> v7：skip_cache 加用户微调秒数（−1/+1），旧行空=未微调 */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE skip_cache ADD COLUMN userIntroSec INTEGER")
                db.execSQL("ALTER TABLE skip_cache ADD COLUMN userOutroSec INTEGER")
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "audiobook.db",
            )
                // 3->4 正式迁移（sources 加 format/capabilities/description/srcUrl），
                // 书架/历史/源原样保留；fallback 只兜更早版本（无迁移路径时才破坏重建）。
                .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                .fallbackToDestructiveMigration()
                .build()
                .also { instance = it }
        }
    }
}

// ---- 实体 <-> Book 映射（书架/历史点按时用存的 sourceKey+bookUrl 重建 Book）----

fun ShelfEntity.toBook(): Book = Book(
    id = key,
    title = cleanBookTitle(title),
    author = author,
    narrator = narrator,
    sourceName = sourceName,
    category = category,
    chapterCount = chapterCount,
    coverColor = coverColor,
    coverUrl = coverUrl,
    intro = cleanBookIntro(intro),
    plays = plays,
    playsCount = playsCount,
    rating = rating,
    updated = updatedText,
    tags = if (tags.isEmpty()) emptyList() else tags.split("\u0001"),
    sourceKey = sourceKey,
    bookUrl = bookUrl,
    urlAsIs = urlAsIs,
)

fun HistoryEntity.toBook(): Book = Book(
    id = bookKey,
    title = cleanBookTitle(title),
    author = author,
    narrator = narrator,
    sourceName = sourceName,
    category = "",
    chapterCount = chapterCount,
    coverColor = coverColor,
    coverUrl = coverUrl,
    intro = "",
    plays = "",
    playsCount = 0,
    rating = "",
    updated = "",
    tags = emptyList(),
    sourceKey = sourceKey,
    bookUrl = bookUrl,
    urlAsIs = urlAsIs,
)

fun Book.toShelfEntity(
    chapterIndex: Int,
    chapterTitle: String,
    durationSec: Int,
    positionSec: Int,
    progress: Float,
    updatedAt: Long,
): ShelfEntity = ShelfEntity(
    key = id,
    sourceKey = sourceKey,
    bookUrl = bookUrl,
    urlAsIs = urlAsIs,
    title = cleanBookTitle(title),
    author = author,
    narrator = narrator,
    sourceName = sourceName,
    category = category,
    coverUrl = coverUrl,
    coverColor = coverColor,
    intro = cleanBookIntro(intro),
    plays = plays,
    playsCount = playsCount,
    rating = rating,
    updatedText = updated,
    tags = tags.joinToString("\u0001"),
    chapterCount = chapterCount,
    chapterIndex = chapterIndex,
    chapterTitle = chapterTitle,
    durationSec = durationSec,
    positionSec = positionSec,
    progress = progress,
    updatedAt = updatedAt,
)

/** 历史行 -> 统计入参（growthOf/listenStats 按 listenedSec + daysAgo 算） */
fun HistoryEntity.toHistoryItem(todayEpoch: Long): HistoryItem = HistoryItem(
    bookId = bookKey,
    chapterIndex = chapterIndex,
    positionSec = positionSec,
    progress = progress,
    playedAt = fmtRelativeTime(updatedAt),
    listenedSec = listenedSec,
    daysAgo = (todayEpoch - dayEpoch).toInt().coerceAtLeast(0),
)

/** 相对时间文案：刚刚 / 今天 08:12 / 昨天 22:05 / 3天前 / 2026-12-20 */
fun fmtRelativeTime(ms: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (ms <= 0) return ""
    val diffMin = (nowMs - ms) / 60_000
    if (diffMin < 1) return "刚刚"
    val cal = Calendar.getInstance().apply { timeInMillis = ms }
    val today = Calendar.getInstance().apply { timeInMillis = nowMs }
    val time = SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(ms))
    val dayDiff = dayEpochOf(today) - dayEpochOf(cal)
    return when {
        dayDiff == 0L -> "今天 $time"
        dayDiff == 1L -> "昨天 $time"
        dayDiff in 2..6 -> "${dayDiff}天前"
        else -> SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(ms))
    }
}

private fun dayEpochOf(cal: Calendar): Long {
    val c = cal.clone() as Calendar
    c.set(Calendar.HOUR_OF_DAY, 0)
    c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    // 以本地午夜毫秒换算天数，夏令时地区可能差 1 小时，取整后误差不跨天
    return c.timeInMillis / 86_400_000L
}
