package com.clashgo.android.data.store

import android.content.Context
import com.clashgo.android.domain.model.OverrideFormat
import com.clashgo.android.domain.model.OverrideProfile
import com.clashgo.android.domain.model.OverrideSourceType
import com.clashgo.android.platform.PlatformStorage
import com.clashgo.android.platform.StorageKeys
import com.clashgo.android.util.AppLogger
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 随包内置的「默认」覆写：首次启动把 assets 里的脚本写进覆写列表，之后只是普通覆写。
// 只注入一次（标记持久化），用户删掉后不再复活，否则会出现删不干净的内置条目。
class DefaultOverrideSeeder(
    private val context: Context,
    private val storage: PlatformStorage,
    private val store: OverrideProfileStore,
    private val defaultName: String,
    private val scope: CoroutineScope,
) {

    fun seed() {
        if (storage.getString(StorageKeys.OVERRIDE_DEFAULT_SEEDED, "false") == "true") return
        scope.launch {
            runCatching { inject() }
                .onFailure { AppLogger.warn(TAG, "failed to seed the built-in default override", it) }
        }
    }

    private suspend fun inject() = withContext(Dispatchers.IO) {
        // 内容文件与列表分两次落盘，中途失败时下次启动按 id 补写，不会重复插入条目。
        if (store.find(BUILTIN_ID) == null) {
            val content = context.assets.open(ASSET_PATH).bufferedReader().use { it.readText() }
            val now = Clock.System.now()
            store.save(
                OverrideProfile(
                    id = BUILTIN_ID,
                    name = defaultName,
                    sourceType = OverrideSourceType.Local,
                    format = OverrideFormat.JavaScript,
                    sourceLocation = ASSET_NAME,
                    createdAt = now,
                    lastUpdatedAt = now,
                ),
                content,
            )
        }
        storage.putString(StorageKeys.OVERRIDE_DEFAULT_SEEDED, "true")
    }

    private companion object {
        const val BUILTIN_ID = "default"
        const val ASSET_PATH = "overrides/default.js"
        const val ASSET_NAME = "default.js"
        const val TAG = "DefaultOverrideSeeder"
    }
}
