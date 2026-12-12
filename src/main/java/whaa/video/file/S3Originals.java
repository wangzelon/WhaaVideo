package whaa.video.file;

import java.net.URI;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.Delete;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;
import software.amazon.awssdk.services.s3.model.S3Exception;

@Component
@ConditionalOnExpression("!'${whaa.storage.endpoint:}'.isBlank()")
class S3Originals implements Originals {

    private static final Logger log = LoggerFactory.getLogger(S3Originals.class);

    private final S3Client client;
    private final String bucket;

    S3Originals(
            @Value("${whaa.storage.endpoint}") String endpoint,
            @Value("${whaa.storage.region:us-east-1}") String region,
            @Value("${whaa.storage.access-key}") String accessKey,
            @Value("${whaa.storage.secret-key}") String secretKey,
            @Value("${whaa.storage.bucket}") String bucket) {
        this.bucket = bucket;
        this.client = S3Client.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.of(region))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
                .forcePathStyle(true)
                .build();
        ensureBucket();
    }

    @Override
    public void put(String key, byte[] body) {
        client.putObject(PutObjectRequest.builder().bucket(bucket).key(key).build(), RequestBody.fromBytes(body));
    }

    @Override
    public void put(String key, InputStream body, long length) {
        client.putObject(
                PutObjectRequest.builder().bucket(bucket).key(key).build(),
                RequestBody.fromInputStream(body, length));
    }

    @Override
    public byte[] get(String key) {
        try (StoredObject object = open(key)) {
            return object.body().readAllBytes();
        } catch (IOException ex) {
            throw new IllegalStateException("Stored file content could not be read", ex);
        }
    }

    @Override
    public StoredObject open(String key) {
        try {
            var response = client.getObject(GetObjectRequest.builder().bucket(bucket).key(key).build());
            Long length = response.response().contentLength();
            return new StoredObject(length == null ? -1 : length, response);
        } catch (NoSuchKeyException ex) {
            throw new IllegalArgumentException("Stored file content is missing", ex);
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                throw new IllegalArgumentException("Stored file content is missing", ex);
            }
            throw ex;
        }
    }

    @Override
    public boolean exists(String key) {
        try {
            client.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build());
            return true;
        } catch (NoSuchKeyException ex) {
            return false;
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                return false;
            }
            throw ex;
        }
    }

    @Override
    public void copyTo(String key, Path destination) throws IOException {
        try {
            client.getObject(
                    GetObjectRequest.builder().bucket(bucket).key(key).build(),
                    ResponseTransformer.toFile(destination));
        } catch (NoSuchKeyException ex) {
            throw new IllegalArgumentException("Stored file content is missing", ex);
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                throw new IllegalArgumentException("Stored file content is missing", ex);
            }
            throw ex;
        }
    }

    @Override
    public void remove(String key) {
        client.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
    }

    @Override
    public void removePrefix(String prefix) {
        String continuationToken = null;
        do {
            var request = ListObjectsV2Request.builder().bucket(bucket).prefix(prefix);
            if (continuationToken != null) {
                request.continuationToken(continuationToken);
            }
            var page = client.listObjectsV2(request.build());
            if (!page.contents().isEmpty()) {
                var objects = page.contents().stream()
                        .map(object -> ObjectIdentifier.builder().key(object.key()).build())
                        .toList();
                client.deleteObjects(DeleteObjectsRequest.builder()
                        .bucket(bucket)
                        .delete(Delete.builder().objects(objects).quiet(true).build())
                        .build());
            }
            continuationToken = page.nextContinuationToken();
        } while (continuationToken != null);
    }

    private void ensureBucket() {
        try {
            client.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
        } catch (S3Exception ex) {
            client.createBucket(CreateBucketRequest.builder().bucket(bucket).build());
            log.info("Created object storage bucket {}", bucket);
        }
    }
}
