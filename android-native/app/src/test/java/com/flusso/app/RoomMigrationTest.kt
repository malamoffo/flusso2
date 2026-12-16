package com.flusso.app

import androidx.sqlite.db.SupportSQLiteDatabase
import com.flusso.app.data.db.FlussoDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

class RoomMigrationTest {

    @Test
    fun migration1To2_executesExpectedCompositeIndexStatements() {
        val executedSql = mutableListOf<String>()

        val dbProxy = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
            object : InvocationHandler {
                override fun invoke(proxy: Any?, method: Method, args: Array<out Any>?): Any? {
                    if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                        executedSql.add(args[0] as String)
                    }
                    return null
                }
            }
        ) as SupportSQLiteDatabase

        FlussoDatabase.MIGRATION_1_2.migrate(dbProxy)

        assertEquals(6, executedSql.size)
        assertTrue(executedSql.any { it.contains("index_articles_isFavorite_pubDate") && it.contains("`isFavorite`, `pubDate`") })
        assertTrue(executedSql.any { it.contains("index_articles_isRead_pubDate") && it.contains("`isRead`, `pubDate`") })
        assertTrue(executedSql.any { it.contains("index_articles_feedId_isRead_pubDate") && it.contains("`feedId`, `isRead`, `pubDate`") })
        assertTrue(executedSql.any { it.contains("index_reddit_posts_isFavorite_createdUtc") && it.contains("`isFavorite`, `createdUtc`") })
        assertTrue(executedSql.any { it.contains("index_reddit_posts_isRead_createdUtc") && it.contains("`isRead`, `createdUtc`") })
        assertTrue(executedSql.any { it.contains("index_reddit_posts_subredditId_isRead_createdUtc") && it.contains("`subredditId`, `isRead`, `createdUtc`") })
    }
}
