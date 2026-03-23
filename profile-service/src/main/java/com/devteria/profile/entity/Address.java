package com.devteria.profile.entity;

import org.springframework.data.neo4j.core.schema.GeneratedValue;
import org.springframework.data.neo4j.core.schema.Id;
import org.springframework.data.neo4j.core.schema.Node;
import org.springframework.data.neo4j.core.support.UUIDStringGenerator;

import lombok.*;
import lombok.experimental.FieldDefaults;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Node("address")
public class Address {
    @Id
    @GeneratedValue(generatorClass = UUIDStringGenerator.class)
    String id;

    String province;
    String district;
    String ward;
    String detail;
    Boolean isActive;
}
