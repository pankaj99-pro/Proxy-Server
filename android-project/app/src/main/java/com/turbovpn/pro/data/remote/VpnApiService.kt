package com.turbovpn.pro.data.remote

import com.turbovpn.pro.data.model.IpTelemetryResponse
import com.turbovpn.pro.data.model.IpWhoIsResponse
import com.turbovpn.pro.data.model.PeerProvisionRequest
import com.turbovpn.pro.data.model.PeerProvisionResponse
import com.turbovpn.pro.data.model.ServerListResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Url

interface VpnApiService {

    @GET
    suspend fun fetchServers(@Url url: String): Response<ServerListResponse>

    @POST
    suspend fun provisionPeer(
        @Url url: String,
        @Header("Authorization") authorization: String? = null,
        @Body request: PeerProvisionRequest
    ): Response<PeerProvisionResponse>

    @GET
    suspend fun fetchPublicIpTelemetry(@Url url: String = "https://ipapi.co/json/"): Response<IpTelemetryResponse>

    @GET
    suspend fun fetchIpWhoIsTelemetry(@Url url: String = "https://ipwho.is/"): Response<IpWhoIsResponse>
}
