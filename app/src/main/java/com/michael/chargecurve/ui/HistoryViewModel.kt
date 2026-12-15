package com.michael.chargecurve.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.michael.chargecurve.data.ChargeDatabase
import com.michael.chargecurve.data.Session
import com.michael.chargecurve.data.SessionStats
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** 会话及其充放电统计 */
data class SessionWithStats(val session: Session, val stats: SessionStats?)

class HistoryViewModel(app: Application) : AndroidViewModel(app) {

    private val db = ChargeDatabase.get(app)

    /** 按开始时间倒序的历史会话列表 */
    val sessions: Flow<List<Session>> = db.sessionDao().observeAll()

    /** 会话 + 充放电统计（同时监听会话表与采样表变化，进行中会话的 mAh 实时刷新） */
    val sessionWithStats: Flow<List<SessionWithStats>> = combine(
        sessions,
        db.sampleDao().observeAllStats()
    ) { sessions, stats ->
        val map = stats.associateBy { it.sessionId }
        sessions.map { SessionWithStats(it, map[it.id]) }
    }
}
