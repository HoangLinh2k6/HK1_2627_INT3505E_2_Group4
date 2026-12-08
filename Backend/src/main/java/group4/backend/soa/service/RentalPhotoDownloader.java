package group4.backend.soa.service;

import group4.backend.soa.entity.RentalPhoto;

public interface RentalPhotoDownloader {
    DownloadedPhoto download(RentalPhoto photo);

    record DownloadedPhoto(byte[] bytes, String contentType) {
    }
}
