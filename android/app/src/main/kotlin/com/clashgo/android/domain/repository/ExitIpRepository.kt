package com.clashgo.android.domain.repository

import com.clashgo.android.domain.model.ExitIpInfo

interface ExitIpRepository {
    suspend fun lookup(): ExitIpInfo?
}
