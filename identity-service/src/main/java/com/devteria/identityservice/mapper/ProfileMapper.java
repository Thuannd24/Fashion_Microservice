package com.devteria.identityservice.mapper;


import com.devteria.identityservice.dto.request.ProfileCreationRequest;
import com.devteria.identityservice.dto.request.UserCreationRequest;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface ProfileMapper {
    ProfileCreationRequest toProfileCreationRequest(UserCreationRequest request);
}
