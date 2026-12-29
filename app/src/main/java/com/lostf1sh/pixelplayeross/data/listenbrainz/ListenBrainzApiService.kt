package com.lostf1sh.pixelplayeross.data.listenbrainz

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Retrofit interface for the ListenBrainz API.
 * Authorization header format: `Token <user token>`.
 */
interface ListenBrainzApiService {

    @POST("1/submit-listens")
    suspend fun submitListens(
        @Header("Authorization") authorization: String,
        @Body submission: ListenBrainzSubmission
    ): Response<Unit>

    @GET("1/validate-token")
    suspend fun validateToken(
        @Header("Authorization") authorization: String
    ): Response<ListenBrainzTokenValidation>

    @GET("1/user/{userName}/listen-count")
    suspend fun getListenCount(
        @Header("Authorization") authorization: String,
        @Path("userName") userName: String
    ): Response<ListenBrainzListenCountResponse>

    /** Newest first; [maxTs] (epoch seconds) returns only listens strictly older than it. */
    @GET("1/user/{userName}/listens")
    suspend fun getListens(
        @Header("Authorization") authorization: String,
        @Path("userName") userName: String,
        @Query("max_ts") maxTs: Long?,
        @Query("count") count: Int
    ): Response<ListenBrainzListensResponse>

    @GET("1/user/{userName}/playing-now")
    suspend fun getPlayingNow(
        @Header("Authorization") authorization: String,
        @Path("userName") userName: String
    ): Response<ListenBrainzPlayingNowResponse>
}
