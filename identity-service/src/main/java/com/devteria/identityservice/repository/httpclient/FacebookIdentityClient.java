package com.devteria.identityservice.repository.httpclient;

// ...existing code...

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.devteria.identityservice.dto.response.FacebookTokenResponse;

@FeignClient(name = "facebook-identity-client", url = "https://graph.facebook.com")
public interface FacebookIdentityClient {

    @GetMapping("/v18.0/oauth/access_token")
    FacebookTokenResponse exchangeToken(
            @RequestParam("code") String code,
            @RequestParam("client_id") String clientId,
            @RequestParam("client_secret") String clientSecret,
            @RequestParam("redirect_uri") String redirectUri);
}
