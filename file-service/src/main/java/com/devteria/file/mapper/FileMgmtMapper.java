package com.devteria.file.mapper;

import com.devteria.file.dto.FileInfo;
import com.devteria.file.entity.FileMgmt;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface FileMgmtMapper {
    // mapping id vs name giong nhau trong fileinfo va filemgmt
    @Mapping(target = "id", source = "name")

    FileMgmt toFileMgmt(FileInfo fileInfo);
}
