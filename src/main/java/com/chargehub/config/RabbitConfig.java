package com.chargehub.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 预约超时取消：TTL 队列 + 死信队列实现延迟消息，不依赖 delayed-message 插件。
 *
 * <pre>
 * 预约成功 → reservation.delay.exchange → reservation.delay.queue（无消费者，x-message-ttl = 保留时长）
 *          → 到期成为死信 → reservation.dlx.exchange → reservation.timeout.queue → 消费者检查并取消
 * </pre>
 *
 * 用队列级 TTL 而不是消息级 TTL：消息级 TTL 只在队头检查，前面一条 TTL 长的消息会挡住后面 TTL 短的。
 * 这里所有预约的保留时长相同，队列级 TTL 天然按顺序到期，没有这个问题。
 */
@Configuration
public class RabbitConfig {

    public static final String DELAY_EXCHANGE = "reservation.delay.exchange";
    public static final String DELAY_QUEUE = "reservation.delay.queue";
    public static final String DLX_EXCHANGE = "reservation.dlx.exchange";
    public static final String TIMEOUT_QUEUE = "reservation.timeout.queue";
    public static final String ROUTING_KEY = "reservation.timeout";

    @Bean
    public DirectExchange delayExchange() {
        return new DirectExchange(DELAY_EXCHANGE, true, false);
    }

    @Bean
    public Queue delayQueue(AppProperties props) {
        return QueueBuilder.durable(DELAY_QUEUE)
                .ttl((int) props.reservation().holdTime().toMillis())
                .deadLetterExchange(DLX_EXCHANGE)
                .deadLetterRoutingKey(ROUTING_KEY)
                .build();
    }

    @Bean
    public Binding delayBinding(Queue delayQueue, DirectExchange delayExchange) {
        return BindingBuilder.bind(delayQueue).to(delayExchange).with(ROUTING_KEY);
    }

    @Bean
    public DirectExchange dlxExchange() {
        return new DirectExchange(DLX_EXCHANGE, true, false);
    }

    @Bean
    public Queue timeoutQueue() {
        return QueueBuilder.durable(TIMEOUT_QUEUE).build();
    }

    @Bean
    public Binding timeoutBinding(Queue timeoutQueue, DirectExchange dlxExchange) {
        return BindingBuilder.bind(timeoutQueue).to(dlxExchange).with(ROUTING_KEY);
    }

    @Bean
    public MessageConverter jsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory, MessageConverter converter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(converter);
        template.setMandatory(true);
        return template;
    }
}
