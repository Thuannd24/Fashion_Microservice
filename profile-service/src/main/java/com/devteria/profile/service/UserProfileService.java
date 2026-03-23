package com.devteria.profile.service;

import com.devteria.profile.dto.request.AddressRequest;
import com.devteria.profile.dto.request.SearchUserRequest;
import com.devteria.profile.dto.request.UpdateProfileRequest;
import com.devteria.profile.entity.Address;
import com.devteria.profile.exception.AppException;
import com.devteria.profile.exception.ErrorCode;
import com.devteria.profile.mapper.AddressMapper;
import com.devteria.profile.repository.httpclient.FileClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import com.devteria.profile.dto.request.ProfileCreationRequest;
import com.devteria.profile.dto.response.UserProfileResponse;
import com.devteria.profile.entity.UserProfile;
import com.devteria.profile.mapper.UserProfileMapper;
import com.devteria.profile.repository.UserProfileRepository;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Slf4j
public class UserProfileService {
    UserProfileRepository userProfileRepository;
    FileClient fileClient;

    UserProfileMapper userProfileMapper;
    AddressMapper addressMapper;

    public UserProfileResponse createProfile(ProfileCreationRequest request) {
        UserProfile userProfile = userProfileMapper.toUserProfile(request);
        userProfile = userProfileRepository.save(userProfile);
        return userProfileMapper.toUserProfileResponse(userProfile);
    }

    public UserProfileResponse getByUserId(String userId) {
        UserProfile userProfile =
                userProfileRepository.findByUserId(userId)
                        .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));

        return userProfileMapper.toUserProfileResponse(userProfile);
    }

    public UserProfileResponse getProfile(String id) {
        UserProfile userProfile =
                userProfileRepository.findById(id).orElseThrow(
                        () -> new AppException(ErrorCode.USER_NOT_EXISTED));

        return userProfileMapper.toUserProfileResponse(userProfile);
    }

    @PreAuthorize("hasRole('ADMIN')")
    public List<UserProfileResponse> getAllProfiles() {
        var profiles = userProfileRepository.findAll();

        return profiles.stream().map(userProfileMapper::toUserProfileResponse).toList();
    }

    public UserProfileResponse getMyProfile() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        String userId = authentication.getName();

        var profile = userProfileRepository.findByUserId(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));

        return userProfileMapper.toUserProfileResponse(profile);
    }

    public UserProfileResponse updateMyProfile(UpdateProfileRequest request) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        String userId = authentication.getName();

        var profile = userProfileRepository.findByUserId(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));

        userProfileMapper.update(profile, request);

        return userProfileMapper.toUserProfileResponse(userProfileRepository.save(profile));
    }

    public UserProfileResponse updateAvatar(MultipartFile file) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        String userId = authentication.getName();

        var profile = userProfileRepository.findByUserId(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));

        var response = fileClient.uploadMedia(file);

        profile.setAvatar(response.getResult().getUrl());

        return userProfileMapper.toUserProfileResponse(userProfileRepository.save(profile));
    }

    public List<UserProfileResponse> search(SearchUserRequest request) {
        var userId = SecurityContextHolder.getContext().getAuthentication().getName();
        List<UserProfile> userProfiles = userProfileRepository.findAllByUsernameLike(request.getKeyword());
        return userProfiles.stream()
                .filter(userProfile -> !userId.equals(userProfile.getUserId()))
                .map(userProfileMapper::toUserProfileResponse)
                .toList();
    }

    // --- Quản lý Address ---
    public UserProfileResponse addAddress(AddressRequest request) {
        var userId = SecurityContextHolder.getContext().getAuthentication().getName();
        var profile = userProfileRepository.findByUserId(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));

        if (profile.getAddresses() == null) {
            profile.setAddresses(new ArrayList<>());
        }

        Address newAddress = addressMapper.toAddress(request);
        
        // Nếu user tick chọn là active thì reset các địa chỉ cũ
        if (Boolean.TRUE.equals(request.getIsActive())) {
            profile.getAddresses().forEach(addr -> addr.setIsActive(false));
        } else if (profile.getAddresses().isEmpty()) {
            // Nếu chưa có địa chỉ nào, mặc định là active
            newAddress.setIsActive(true);
        }

        profile.getAddresses().add(newAddress);
        return userProfileMapper.toUserProfileResponse(userProfileRepository.save(profile));
    }

    public UserProfileResponse updateAddress(String addressId, AddressRequest request) {
        var userId = SecurityContextHolder.getContext().getAuthentication().getName();
        var profile = userProfileRepository.findByUserId(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));

        if (profile.getAddresses() == null) {
            throw new AppException(ErrorCode.ADDRESS_NOT_FOUND);
        }

        Optional<Address> addressOptional = profile.getAddresses().stream()
                .filter(addr -> addr.getId().equals(addressId))
                .findFirst();

        if (addressOptional.isEmpty()) {
            throw new AppException(ErrorCode.ADDRESS_NOT_FOUND);
        }

        Address addressToUpdate = addressOptional.get();

        // Xử lý active
        if (Boolean.TRUE.equals(request.getIsActive()) && !Boolean.TRUE.equals(addressToUpdate.getIsActive())) {
             profile.getAddresses().forEach(addr -> addr.setIsActive(false));
             request.setIsActive(true);
        }

        addressMapper.update(addressToUpdate, request);

        return userProfileMapper.toUserProfileResponse(userProfileRepository.save(profile));
    }

    public UserProfileResponse deleteAddress(String addressId) {
        var userId = SecurityContextHolder.getContext().getAuthentication().getName();
        var profile = userProfileRepository.findByUserId(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));

        if (profile.getAddresses() == null) {
             return userProfileMapper.toUserProfileResponse(profile);
        }

        profile.getAddresses().removeIf(addr -> addr.getId().equals(addressId));

        // Nếu xoá đi cái active mà vẫn còn địa chỉ thì set active cho cái đầu tiên
        if (profile.getAddresses().stream().noneMatch(addr -> Boolean.TRUE.equals(addr.getIsActive())) && !profile.getAddresses().isEmpty()) {
             profile.getAddresses().get(0).setIsActive(true);
        }

        return userProfileMapper.toUserProfileResponse(userProfileRepository.save(profile));
    }
}