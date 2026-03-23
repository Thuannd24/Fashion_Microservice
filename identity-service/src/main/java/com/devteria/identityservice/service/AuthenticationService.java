package com.devteria.identityservice.service;

import java.text.ParseException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import com.devteria.identityservice.repository.httpclient.ProfileClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import com.devteria.identityservice.constant.PredefinedRole;
import com.devteria.identityservice.dto.request.*;
import com.devteria.identityservice.dto.response.AuthenticationResponse;
import com.devteria.identityservice.dto.response.FacebookTokenResponse;
import com.devteria.identityservice.dto.response.FacebookUserInfo;
import com.devteria.identityservice.dto.response.IntrospectResponse;
import com.devteria.identityservice.entity.InvalidatedToken;
import com.devteria.identityservice.entity.RefreshToken;
import com.devteria.identityservice.entity.Role;
import com.devteria.identityservice.entity.User;
import com.devteria.identityservice.exception.AppException;
import com.devteria.identityservice.exception.ErrorCode;
import com.devteria.identityservice.repository.InvalidatedTokenRepository;
import com.devteria.identityservice.repository.RefreshTokenRepository;
import com.devteria.identityservice.repository.UserRepository;
import com.devteria.identityservice.repository.httpclient.FacebookIdentityClient;
import com.devteria.identityservice.repository.httpclient.FacebookUserClient;
import com.devteria.identityservice.repository.httpclient.OutboundIdentityClient;
import com.devteria.identityservice.repository.httpclient.OutboundUserClient;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.NonFinal;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class AuthenticationService {
    private static final String ACCESS_TOKEN_AUDIENCE = "api_access";
    private static final String REFRESH_TOKEN_AUDIENCE = "token_refresh";

    OutboundIdentityClient outboundIdentityClient;
    UserRepository userRepository;
    InvalidatedTokenRepository invalidatedTokenRepository;
    RefreshTokenRepository refreshTokenRepository;
    OutboundUserClient outboundUserClient;
    ProfileClient profileClient;

    // Clients Facebook
    FacebookIdentityClient facebookIdentityClient;
    FacebookUserClient facebookUserClient;

    @NonFinal
    @Value("${jwt.signerKey}")
    String SIGNER_KEY;

    @NonFinal
    @Value("${jwt.valid-duration}")
    long VALID_DURATION;

    @NonFinal
    @Value("${jwt.refreshable-duration}")
    long REFRESHABLE_DURATION;

    @NonFinal
    @Value("${outbound.identity.client-id}")
    String CLIENT_ID;

    @NonFinal
    @Value("${outbound.identity.client-secret}")
    String CLIENT_SECRET;

    @NonFinal
    @Value("${outbound.identity.redirect-uri}")
    String REDIRECT_URI;

    // Cấu hình Facebook (khớp với outbound.facebook.* trong application.yaml)
    @NonFinal
    @Value("${outbound.facebook.client-id}")
    String facebookClientId;

    @NonFinal
    @Value("${outbound.facebook.client-secret}")
    String facebookClientSecret;

    @NonFinal
    @Value("${outbound.facebook.redirect-uri}")
    String facebookRedirectUri;

    @NonFinal
    String GRANT_TYPE = "authorization_code";

    public AuthenticationResponse outboundAuthenticate(String code) {
        var response = outboundIdentityClient.exchangeToken(ExchangeTokenRequest.builder()
                .code(code)
                .clientId(CLIENT_ID)
                .clientSecret(CLIENT_SECRET)
                .redirectUri(REDIRECT_URI)
                .grantType(GRANT_TYPE)
                .build());
        var userInfo = outboundUserClient.getUserInfo("json", response.getAccessToken());
        Set<Role> roles = new HashSet<>();
        roles.add(Role.builder().name(PredefinedRole.CUSTOMER_ROLE).build());
        var user = userRepository
                .findByUsername(userInfo.getEmail())
                .orElseGet(() -> {
                    User newUser = userRepository.save(User.builder()
                            .username(userInfo.getEmail())
                            .roles(roles)
                            .build());
                    ProfileCreationRequest request = ProfileCreationRequest.builder()
                            .userId(newUser.getId())
                            .firstName(userInfo.getGivenName())
                            .lastName(userInfo.getFamilyName())
                            .build();
                    profileClient.createProfile(request);
                    return newUser;
                });

        var token = generateToken(user);
        var refreshToken = generateRefreshToken(user);

        return AuthenticationResponse.builder()
                .accessToken(token)
                .refreshToken(refreshToken)
                .build();
    }

    public IntrospectResponse introspect(IntrospectRequest request) throws JOSEException, ParseException {
        var token = request.getAccessToken();
        boolean isValid = true;

        if (token == null || token.isEmpty()) {
            isValid = false;
        } else {
            try {
                verifyToken(token, ACCESS_TOKEN_AUDIENCE);
            } catch (AppException e) {
                isValid = false;
            }
        }

        return IntrospectResponse.builder().valid(isValid).build();
    }

    public AuthenticationResponse authenticate(AuthenticationRequest request) {
        PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(10);
        var user = userRepository
                .findByUsername(request.getUsername())
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));

        boolean authenticated = passwordEncoder.matches(request.getPassword(), user.getPassword());

        if (!authenticated) throw new AppException(ErrorCode.UNAUTHENTICATED);

        var token = generateToken(user);
        var refreshToken = generateRefreshToken(user);

        return AuthenticationResponse.builder()
                .accessToken(token) // Changed from .token(token)
                .refreshToken(refreshToken)
                .authenticated(true)
                .build();
    }

    public void logout(LogoutRequest request) throws ParseException, JOSEException {
        try {
            // 1. Vô hiệu hóa Refresh Token (xóa khỏi DB)
            var signedRefreshToken = verifyToken(request.getRefreshToken(), REFRESH_TOKEN_AUDIENCE);
            String refreshTokenJit = signedRefreshToken.getJWTClaimsSet().getJWTID();
            refreshTokenRepository.deleteById(refreshTokenJit);

            // 2. Vô hiệu hóa Access Token (thêm vào blacklist)
            var signedAccessToken = verifyToken(request.getAccessToken(), ACCESS_TOKEN_AUDIENCE);
            String accessTokenJit = signedAccessToken.getJWTClaimsSet().getJWTID();
            Date accessTokenExpiryTime = signedAccessToken.getJWTClaimsSet().getExpirationTime();

            InvalidatedToken invalidatedToken = InvalidatedToken.builder()
                    .id(accessTokenJit)
                    .expiryTime(accessTokenExpiryTime)
                    .build();
            invalidatedTokenRepository.save(invalidatedToken);

        } catch (AppException exception) {
            log.info("Token already expired or invalid");
        }
    }

    public AuthenticationResponse refreshToken(RefreshRequest request) throws ParseException, JOSEException {
        var signedJWT = verifyToken(request.getRefreshToken(), REFRESH_TOKEN_AUDIENCE);

        var jit = signedJWT.getJWTClaimsSet().getJWTID();

        var refreshToken =
                refreshTokenRepository.findById(jit).orElseThrow(() -> new AppException(ErrorCode.UNAUTHENTICATED));

        refreshTokenRepository.delete(refreshToken);

        var username = signedJWT.getJWTClaimsSet().getSubject();

        var user =
                userRepository.findByUsername(username).orElseThrow(() -> new AppException(ErrorCode.UNAUTHENTICATED));

        var token = generateToken(user);
        var newRefreshToken = generateRefreshToken(user);

        return AuthenticationResponse.builder()
                .accessToken(token) // Changed from .token(token)
                .refreshToken(newRefreshToken)
                .authenticated(true)
                .build();
    }

    public AuthenticationResponse outboundAuthenticateFacebook(String code) {
        // 1. Đổi code -> access token Facebook
        FacebookTokenResponse tokenResponse =
                facebookIdentityClient.exchangeToken(code, facebookClientId, facebookClientSecret, facebookRedirectUri);

        // 2. Lấy user info từ Facebook
        FacebookUserInfo userInfo = facebookUserClient.getUserInfo(
                "Bearer " + tokenResponse.getAccessToken(), "id,first_name,last_name,email");

        // 3. Tìm hoặc tạo user nội bộ
        Set<Role> roles = new HashSet<>();
        roles.add(Role.builder().name(PredefinedRole.CUSTOMER_ROLE).build());

        String rawEmail = userInfo.getEmail();
        final String resolvedEmail =
                (rawEmail == null || rawEmail.isBlank()) ? userInfo.getId().substring(1, 6) : rawEmail;

        User user = userRepository
                .findByUsername(resolvedEmail)
                .orElseGet(() -> {
                    User newUser = userRepository.save(User.builder()
                            .username(resolvedEmail)
                            .roles(roles)
                            .build());
                    ProfileCreationRequest request = ProfileCreationRequest.builder()
                            .userId(newUser.getId())
                            .firstName(userInfo.getFirstName())
                            .lastName(userInfo.getLastName())
                            .build();
                    profileClient.createProfile(request);
                    return newUser;
                });

        String accessToken = generateToken(user);
        String refreshToken = generateRefreshToken(user);

        return AuthenticationResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .authenticated(true)
                .build();
    }

    private String generateToken(User user) {
        JWSHeader header = new JWSHeader(JWSAlgorithm.HS512);

        JWTClaimsSet jwtClaimsSet = new JWTClaimsSet.Builder()
                .subject(user.getId())
                .issuer("Ecommerce.com")
                .issueTime(new Date())
                .expirationTime(new Date(
                        Instant.now().plus(VALID_DURATION, ChronoUnit.SECONDS).toEpochMilli()))
                .jwtID(UUID.randomUUID().toString())
                .claim("scope", buildScope(user))
                .audience(ACCESS_TOKEN_AUDIENCE) // Set audience for access token
                .build();

        Payload payload = new Payload(jwtClaimsSet.toJSONObject());

        JWSObject jwsObject = new JWSObject(header, payload);

        try {
            jwsObject.sign(new MACSigner(SIGNER_KEY.getBytes()));
            return jwsObject.serialize();
        } catch (JOSEException e) {
            log.error("Cannot create token", e);
            throw new RuntimeException(e);
        }
    }

    private String generateRefreshToken(User user) {
        JWSHeader header = new JWSHeader(JWSAlgorithm.HS512);

        String id = UUID.randomUUID().toString();
        Date expiryTime = new Date(
                Instant.now().plus(REFRESHABLE_DURATION, ChronoUnit.SECONDS).toEpochMilli());

        JWTClaimsSet jwtClaimsSet = new JWTClaimsSet.Builder()
                .subject(user.getUsername())
                .issuer("devteria.com")
                .issueTime(new Date())
                .expirationTime(expiryTime)
                .jwtID(id)
                .audience(REFRESH_TOKEN_AUDIENCE) // Set audience for refresh token
                .build();

        Payload payload = new Payload(jwtClaimsSet.toJSONObject());

        JWSObject jwsObject = new JWSObject(header, payload);

        try {
            jwsObject.sign(new MACSigner(SIGNER_KEY.getBytes()));

            RefreshToken refreshToken = RefreshToken.builder()
                    .id(id)
                    .username(user.getUsername())
                    .expiryTime(expiryTime)
                    .build();
            refreshTokenRepository.save(refreshToken);

            return jwsObject.serialize();
        } catch (JOSEException e) {
            log.error("Cannot create token", e);
            throw new RuntimeException(e);
        }
    }

    private SignedJWT verifyToken(String token, String expectedAudience) throws JOSEException, ParseException {
        JWSVerifier verifier = new MACVerifier(SIGNER_KEY.getBytes());

        SignedJWT signedJWT = SignedJWT.parse(token);

        var audience = signedJWT.getJWTClaimsSet().getAudience();
        if (audience == null || !audience.contains(expectedAudience)) {
            throw new AppException(ErrorCode.UNAUTHENTICATED);
        }

        Date expiryTime = signedJWT.getJWTClaimsSet().getExpirationTime();

        var verified = signedJWT.verify(verifier);

        if (!(verified && expiryTime.after(new Date()))) throw new AppException(ErrorCode.UNAUTHENTICATED);

        if (expectedAudience.equals(ACCESS_TOKEN_AUDIENCE)
                && invalidatedTokenRepository.existsById(
                        signedJWT.getJWTClaimsSet().getJWTID())) throw new AppException(ErrorCode.UNAUTHENTICATED);

        return signedJWT;
    }

    private String buildScope(User user) {
        StringJoiner stringJoiner = new StringJoiner(" ");

        if (!CollectionUtils.isEmpty(user.getRoles()))
            user.getRoles().forEach(role -> {
                stringJoiner.add("ROLE_" + role.getName());
                if (!CollectionUtils.isEmpty(role.getPermissions()))
                    role.getPermissions().forEach(permission -> stringJoiner.add(permission.getName()));
            });

        return stringJoiner.toString();
    }
}
