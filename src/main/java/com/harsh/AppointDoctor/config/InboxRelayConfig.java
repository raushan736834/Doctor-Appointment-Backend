package com.harsh.AppointDoctor.config;

import com.harsh.AppointDoctor.Services.StompNotificationService;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.*;

@Configuration
@ConditionalOnProperty(name="notifications.cluster.enabled",havingValue="true")
public class InboxRelayConfig {
    @Bean
    public RedisMessageListenerContainer inboxRelay(RedisConnectionFactory factory,
        StompNotificationService service,@Value("${notifications.cluster.channel}") String channel){
        var container=new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        container.addMessageListener((message,pattern)->
            service.receive(new String(message.getBody(),StandardCharsets.UTF_8)),new ChannelTopic(channel));
        return container;
    }
}
