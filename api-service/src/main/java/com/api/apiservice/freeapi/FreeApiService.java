package com.api.apiservice.freeapi;

import com.api.apiservice.freeapi.model.AgeResponse;
import com.api.apiservice.freeapi.model.CatFactResponse;
import com.api.apiservice.freeapi.model.DogResponse;
import com.api.apiservice.freeapi.model.JokeResponse;
import com.api.apiservice.freeapi.model.UserResponse;
import com.api.apiservice.freeapi.model.WeatherResponse;
import com.api.apiservice.freeapi.model.YesNoResponse;

import java.util.List;

/**
 * 免费第三方接口（无需密钥）的抽象。
 */
public interface FreeApiService {

    /** 实时天气 */
    WeatherResponse currentWeather(double lat, double lon);

    /** 随机狗狗图片 */
    DogResponse randomDog();

    /** 随机猫咪冷知识 */
    CatFactResponse catFact();

    /** 根据姓名猜测年龄 */
    AgeResponse guessAge(String name);

    /** 示例用户列表 */
    List<UserResponse> sampleUsers();

    /** 随机笑话 */
    JokeResponse randomJoke();

    /** 随机 yes/no 回答 */
    YesNoResponse yesNo();
}
