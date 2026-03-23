package com.devteria.profile.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;

import com.devteria.profile.dto.request.AddressRequest;
import com.devteria.profile.dto.response.AddressResponse;
import com.devteria.profile.entity.Address;

@Mapper(componentModel = "spring")
public interface AddressMapper {
    Address toAddress(AddressRequest request);

    AddressResponse toAddressResponse(Address entity);

   void update(@MappingTarget Address entity, AddressRequest request);
}