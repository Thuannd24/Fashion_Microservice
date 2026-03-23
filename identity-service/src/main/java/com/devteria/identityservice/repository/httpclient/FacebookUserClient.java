package com.devteria.identityservice.repository.httpclient;

// ...existing code...

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

import com.devteria.identityservice.dto.response.FacebookUserInfo;

@FeignClient(name = "facebook-user-client", url = "https://graph.facebook.com")
public interface FacebookUserClient {

    @GetMapping("/me")
    FacebookUserInfo getUserInfo(
            @RequestHeader("Authorization") String authorization, @RequestParam("fields") String fields);
}
