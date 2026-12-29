-- Keep private profile images separate from user catalog queries.
CREATE TABLE user_profile_photos (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    image_data BYTEA NOT NULL,
    CONSTRAINT chk_profile_photo_size CHECK (octet_length(image_data) BETWEEN 1 AND 524288)
);
