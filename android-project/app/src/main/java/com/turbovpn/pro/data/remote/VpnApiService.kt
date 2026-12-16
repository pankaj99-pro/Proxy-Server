package com.turbovpn.pro.data.remote

import com.turbovpn.pro.data.model.IpTelemetryResponse
import com.turbovpn.pro.data.model.ServerListResponse
import retrofit2.http.GET
import retrofit2.http.Url

interface VpnApiService {

    @GET("api/servers")
    suspend fun fetchServers(): ServerListResponse

    @GET
    suspend fun fetchPublicIpTelemetry(@Url url: String = "https://ipapi.co/json/"): IpTelemetryResponse
}
