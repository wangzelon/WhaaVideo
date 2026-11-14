package whaa.video.file;

import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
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
    public void remove(String key) {
        client.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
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
