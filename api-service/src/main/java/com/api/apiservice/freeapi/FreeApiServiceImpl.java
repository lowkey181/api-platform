package com.api.apiservice.freeapi;

import com.api.apiservice.freeapi.model.AgeResponse;
import com.api.apiservice.freeapi.model.CatFactResponse;
import com.api.apiservice.freeapi.model.DogResponse;
import com.api.apiservice.freeapi.model.JokeResponse;
import com.api.apiservice.freeapi.model.UserResponse;
import com.api.apiservice.freeapi.model.WeatherResponse;
import com.api.apiservice.freeapi.model.YesNoResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;

/**
 * 免费接口实现：通过 RestClient 调用外部公开 API 并映射为本地 DTO。
 * 任意上游异常都会被包装为 FreeApiException，由全局处理器转换为 502。
 */
@Slf4j
@Service
public class FreeApiServiceImpl implements FreeApiService {

    private final RestClient restClient;
    private final FreeApiProperties properties;

    public FreeApiServiceImpl(RestClient freeApiRestClient, FreeApiProperties properties) {
        this.restClient = freeApiRestClient;
        this.properties = properties;
    }

    @Override
    public WeatherResponse currentWeather(double lat, double lon) {
        String url = UriComponentsBuilder.fromHttpUrl(properties.getOpenMeteo())
                .queryParam("latitude", lat)
                .queryParam("longitude", lon)
                .queryParam("current_weather", true)
                .build().toUriString();
        return call(url, WeatherResponse.class, "weather");
    }

    @Override
    public DogResponse randomDog() {
        return call(properties.getDog(), DogResponse.class, "dog");
    }

    @Override
    public CatFactResponse catFact() {
        return call(properties.getCatFact(), CatFactResponse.class, "cat-fact");
    }

    @Override
    public AgeResponse guessAge(String name) {
        String url = UriComponentsBuilder.fromHttpUrl(properties.getAgify())
                .queryParam("name", name)
                .build().toUriString();
        return call(url, AgeResponse.class, "age");
    }

    @Override
    public List<UserResponse> sampleUsers() {
        try {
            log.info("调用免费接口 [users]: {}", properties.getUsers());
            return restClient.get()
                    .uri(properties.getUsers())
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<UserResponse>>() {});
        } catch (Exception e) {
            throw new FreeApiException("调用 users 接口失败: " + e.getMessage());
        }
    }

    @Override
    public JokeResponse randomJoke() {
        return call(properties.getJoke(), JokeResponse.class, "joke");
    }

    @Override
    public YesNoResponse yesNo() {
        return call(properties.getYesNo(), YesNoResponse.class, "yes-no");
    }

    private <T> T call(String url, Class<T> type, String apiName) {
        try {
            log.info("调用免费接口 [{}]: {}", apiName, url);
            return restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(type);
        } catch (Exception e) {
            throw new FreeApiException("调用 " + apiName + " 接口失败: " + e.getMessage());
        }
    }
}
