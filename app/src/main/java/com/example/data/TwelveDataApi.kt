package com.example.data

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class TimeSeriesResponse(
    @Json(name = "meta") val meta: TimeSeriesMeta? = null,
    @Json(name = "values") val values: List<TimeSeriesValue>? = null,
    @Json(name = "status") val status: String? = null,
    @Json(name = "code") val code: Int? = null,
    @Json(name = "message") val message: String? = null,
)

@JsonClass(generateAdapter = true)
data class TimeSeriesMeta(
    @Json(name = "symbol") val symbol: String? = null,
    @Json(name = "interval") val interval: String? = null,
)

@JsonClass(generateAdapter = true)
data class TimeSeriesValue(
    @Json(name = "datetime") val datetime: String? = null,
    @Json(name = "open") val open: String? = null,
    @Json(name = "high") val high: String? = null,
    @Json(name = "low") val low: String? = null,
    @Json(name = "close") val close: String? = null,
    @Json(name = "volume") val volume: String? = null,
)

@JsonClass(generateAdapter = true)
data class PriceResponse(
    @Json(name = "price") val price: String? = null,
    @Json(name = "status") val status: String? = null,
    @Json(name = "code") val code: Int? = null,
    @Json(name = "message") val message: String? = null,
)

interface TwelveDataApi {
    @GET("time_series")
    suspend fun getTimeSeries(
        @Query("symbol") symbol: String,
        @Query("interval") interval: String,
        @Query("outputsize") outputSize: Int = 250,
        @Query("timezone") timezone: String = "UTC",
        @Query("apikey") apiKey: String,
    ): TimeSeriesResponse

    @GET("price")
    suspend fun getLivePrice(
        @Query("symbol") symbol: String,
        @Query("apikey") apiKey: String,
    ): PriceResponse

    companion object {
        private const val BASE_URL = "https://api.twelvedata.com/"

        fun create(): TwelveDataApi {
            val client = OkHttpClient.Builder()
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .writeTimeout(4, TimeUnit.SECONDS)
                .callTimeout(6, TimeUnit.SECONDS)
                .build()

            val moshi = Moshi.Builder()
                .addLast(KotlinJsonAdapterFactory())
                .build()

            return Retrofit.Builder()
                .baseUrl(BASE_URL)
                .client(client)
                .addConverterFactory(MoshiConverterFactory.create(moshi))
                .build()
                .create(TwelveDataApi::class.java)
        }
    }
}
