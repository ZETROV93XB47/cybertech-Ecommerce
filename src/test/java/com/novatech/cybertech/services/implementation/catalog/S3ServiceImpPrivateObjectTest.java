package com.novatech.cybertech.services.implementation.catalog;

import com.novatech.cybertech.services.implementation.S3ServiceImp;
import io.awspring.cloud.s3.S3Template;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** {@link S3ServiceImp#putObject} / {@link S3ServiceImp#getObject}: private documents (invoices). */
@ExtendWith(MockitoExtension.class)
@DisplayName("S3ServiceImp — private objects")
class S3ServiceImpPrivateObjectTest {

    private static final String BUCKET = "cybertech-invoices";
    private static final String KEY = "invoices/2026/FA-2026-000001.pdf";
    private static final byte[] CONTENT = {37, 80, 68, 70};

    @Mock S3Client s3Client;
    @Mock S3Template s3Template;

    private S3ServiceImp service;

    @BeforeEach
    void setUp() {
        service = new S3ServiceImp(s3Client, s3Template);
    }

    @Test
    @DisplayName("existing bucket: checked once, then every object is put with its content type")
    void putInExistingBucket() {
        service.putObject(BUCKET, KEY, CONTENT, "application/pdf");
        service.putObject(BUCKET, "other.pdf", CONTENT, "application/pdf");

        verify(s3Client, times(1)).headBucket(any(HeadBucketRequest.class));
        verify(s3Client, never()).createBucket(any(CreateBucketRequest.class));
        final ArgumentCaptor<PutObjectRequest> request = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3Client, times(2)).putObject(request.capture(), any(RequestBody.class));
        assertThat(request.getAllValues().getFirst().bucket()).isEqualTo(BUCKET);
        assertThat(request.getAllValues().getFirst().key()).isEqualTo(KEY);
        assertThat(request.getAllValues().getFirst().contentType()).isEqualTo("application/pdf");
        verifyNoInteractions(s3Template);
    }

    @Test
    @DisplayName("missing bucket: created (no public policy) before the first object")
    void createsMissingBucket() {
        when(s3Client.headBucket(any(HeadBucketRequest.class))).thenThrow(NoSuchBucketException.builder().build());

        service.putObject(BUCKET, KEY, CONTENT, "application/pdf");

        final ArgumentCaptor<CreateBucketRequest> create = ArgumentCaptor.forClass(CreateBucketRequest.class);
        verify(s3Client).createBucket(create.capture());
        assertThat(create.getValue().bucket()).isEqualTo(BUCKET);
        verify(s3Client).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    @DisplayName("bucket created meanwhile by another instance: the object is still stored")
    void bucketCreatedConcurrently() {
        when(s3Client.headBucket(any(HeadBucketRequest.class))).thenThrow(NoSuchBucketException.builder().build());
        when(s3Client.createBucket(any(CreateBucketRequest.class))).thenThrow(BucketAlreadyOwnedByYouException.builder().build());

        assertThatNoException().isThrownBy(() -> service.putObject(BUCKET, KEY, CONTENT, "application/pdf"));
        verify(s3Client).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    @DisplayName("getObject returns the stored bytes")
    void getObject() {
        when(s3Client.getObjectAsBytes(any(GetObjectRequest.class)))
                .thenReturn(ResponseBytes.fromByteArray(GetObjectResponse.builder().build(), CONTENT));

        assertThat(service.getObject(BUCKET, KEY)).isEqualTo(CONTENT);

        final ArgumentCaptor<GetObjectRequest> request = ArgumentCaptor.forClass(GetObjectRequest.class);
        verify(s3Client).getObjectAsBytes(request.capture());
        assertThat(request.getValue().bucket()).isEqualTo(BUCKET);
        assertThat(request.getValue().key()).isEqualTo(KEY);
    }
}
