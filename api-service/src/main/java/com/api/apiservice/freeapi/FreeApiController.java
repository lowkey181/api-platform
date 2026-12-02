package com.api.apiservice.freeapi;

import com.api.apiservice.freeapi.model.AgeResponse;
import com.api.apiservice.freeapi.model.CatFactResponse;
import com.api.apiservice.freeapi.model.DogResponse;
import com.api.apiservice.freeapi.model.JokeResponse;
import com.api.apiservice.freeapi.model.UserResponse;
import com.api.apiservice.freeapi.model.WeatherResponse;
import com.api.apiservice.freeapi.model.YesNoResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 免费第三方接口（无需密钥）代理。
 * 所有端点挂载在 /free-api 下，可作为网关路由后的业务能力对外提供。
 */
@Slf4j
@RestController
@RequestMapping("/free-api")
public class FreeApiController {

    private final FreeApiService freeApiService;

    public FreeApiController(FreeApiService freeApiService) {
        this.freeApiService = freeApiService;
    }

    @GetMapping
    public Map<String, String> index() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("weather", "GET /free-api/weather?lat=39.9042&lon=116.4074");
        map.put("dog", "GET /free-api/dog");
        map.put("cat-fact", "GET /free-api/cat-fact");
        map.put("age", "GET /free-api/age?name=amber");
        map.put("users", "GET /free-api/users");
        map.put("joke", "GET /free-api/joke");
        map.put("yes-no", "GET /free-api/yes-no");
        return map;
    }

    @GetMapping("/weather")
    public WeatherResponse weather(@RequestParam(defaultValue = "39.9042") double lat,
                                   @RequestParam(defaultValue = "116.4074") double lon) {
        log.info("请求接口：/free-api/weather  lat={}, lon={}", lat, lon);
        return freeApiService.currentWeather(lat, lon);
    }

    @GetMapping("/dog")
    public DogResponse dog() {
        log.info("请求接口：/free-api/dog");
        return freeApiService.randomDog();
    }

    @GetMapping("/cat-fact")
    public CatFactResponse catFact() {
        log.info("请求接口：/free-api/cat-fact");
        return freeApiService.catFact();
    }

    @GetMapping("/age")
    public AgeResponse age(@RequestParam String name) {
        log.info("请求接口：/free-api/age  name={}", name);
        return freeApiService.guessAge(name);
    }

    @GetMapping("/users")
    public List<UserResponse> users() {
        log.info("请求接口：/free-api/users");
        return freeApiService.sampleUsers();
    }

    @GetMapping("/joke")
    public JokeResponse joke() {
        log.info("请求接口：/free-api/joke");
        return freeApiService.randomJoke();
    }

    @GetMapping("/yes-no")
    public YesNoResponse yesNo() {
        log.info("请求接口：/free-api/yes-no");
        return freeApiService.yesNo();
    }
}
