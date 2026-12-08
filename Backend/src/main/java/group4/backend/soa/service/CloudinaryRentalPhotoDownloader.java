package group4.backend.soa.service;

import group4.backend.soa.entity.RentalPhoto;
import group4.backend.soa.error.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class CloudinaryRentalPhotoDownloader implements RentalPhotoDownloader {
    private final CloudinaryRentalPhotos cloudinary;

    @Override
    public DownloadedPhoto download(RentalPhoto photo) {
        if (photo == null) {
            throw ApiException.badGateway("UPSTREAM_STORAGE_ERROR", "Rental photo metadata is missing.");
        }
        String contentType = photo.getContentType();
        if (photo.getCloudinaryPublicId() != null && !photo.getCloudinaryPublicId().isBlank()) {
            byte[] bytes = cloudinary.download(photo.getCloudinaryPublicId(), contentType);
            if (photo.getContentSha256() != null && !photo.getContentSha256().isBlank()
                    && !CloudinaryRentalPhotos.sha256(bytes).equals(photo.getContentSha256())) {
                throw ApiException.badGateway("UPSTREAM_STORAGE_ERROR",
                        "Image storage provider returned data whose integrity checksum does not match.");
            }
            return new DownloadedPhoto(bytes, contentType);
        }
        if (photo.getImage() != null && photo.getImage().length > 0) {
            return new DownloadedPhoto(photo.getImage(), contentType);
        }
        throw ApiException.badGateway("UPSTREAM_STORAGE_ERROR",
                "Rental photo #" + photo.getId() + " has no stored image content.");
    }
}
