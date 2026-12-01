package io.github.springstudent.common.bean;

import io.github.springstudent.common.timer.HashedWheelTimer;
import org.eclipse.paho.client.mqttv3.MqttMessage;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * 管理所有常量
 *
 * @author ZhouNing
 **/
public class Constants {
    public static final int RPC_MQTT_HEARTBEAT_TIMEOUT = 5;
    public static final int RPC_MQTT_REQUEST_TIMEOUT = 5;
    public static final String RPC_MQTT_REQ_TOPIC = "rpc/mqtt/req";
    public static final String RPC_MQTT_RES_TOPIC = "rpc/mqtt/res";
    public static final String RPC_MQTT_HEARTBEAT_TOPIC = "rpc/mqtt/heartbeat";
    public static final byte RPC_MQTT_RES_OK = 0x00;
    public static final byte RPC_MQTT_RES_SERVICE_NOT_FOUND = 0x01;
    public static final byte RPC_MQTT_RES_METHOD_NOT_FOUND = 0x02;
    public static final byte RPC_MQTT_RES_INVOKE_ERROR = 0x03;
    public static final byte RPC_MQTT_RES_REQUEST_TIMEOUT = 0x04;
    public static final byte RPC_MQTT_RES_PUBLISH_ERROR = 0x05;
    public static int RPC_MQTT_CONNECT_TIMEOUT = 30;
    public static int RPC_MQTT_KEEPALIVE_INTERNAL_TIMEOUT = 60;
    public static int RPC_MQTT_RECIEVE_EXECUTOR_NUMS = 20;
    public static HashedWheelTimer HASHED_WHEEL_TIMER = new HashedWheelTimer(new NamedThreadFactory("rpcMqttTimer", true), 100, TimeUnit.MILLISECONDS, 128);

    /**
     * 按路由键（routeKey）隔离的请求主题（调用端→指定服务提供方）。
     * routeKey 是不透明标识，可为任意自定义目标标识。
     * 提供方只订阅自己的请求主题，broker 保证只有目标提供方收到，无需在应用层再过滤。
     *
     * @author ZhouNing
     **/
    public static String rpcReqTopic(String routeKey) {
        checkRouteKey(routeKey);
        return RPC_MQTT_REQ_TOPIC + "/" + routeKey;
    }

    /**
     * 调用端实例专属回执主题（服务提供方→调用端）。
     * 回执路由与提供方身份解耦：由调用端生成实例前缀，提供方照抄请求中的 replyTopic 回执。
     * 不同调用端实例前缀不同，回执天然隔离，不会互相串台。
     *
     * @author ZhouNing
     **/
    public static String rpcReplyTopic(String instanceId) {
        checkRouteKey(instanceId);
        return RPC_MQTT_RES_TOPIC + "/" + instanceId;
    }

    /**
     * 按路由键（routeKey）隔离的回执主题（服务提供方→调用端），
     * 作为请求未携带 replyTopic 时的兜底回执
     *
     * @author ZhouNing
     **/
    public static String rpcResTopic(String routeKey) {
        checkRouteKey(routeKey);
        return RPC_MQTT_RES_TOPIC + "/" + routeKey;
    }

    /**
     * 按路由键（routeKey）隔离的心跳主题（服务提供方→调用端），调用端通配订阅接收全部心跳
     *
     * @author ZhouNing
     **/
    public static String rpcHeartbeatTopic(String routeKey) {
        checkRouteKey(routeKey);
        return RPC_MQTT_HEARTBEAT_TOPIC + "/" + routeKey;
    }

    /**
     * 心跳主题通配订阅（调用端侧订阅）
     *
     * @author ZhouNing
     **/
    public static String rpcHeartbeatTopicFilter() {
        return RPC_MQTT_HEARTBEAT_TOPIC + "/+";
    }

    /**
     * 路由键为 topic 末段，须为 topic 安全字符：非空且不含层级分隔符/通配符
     *
     * @author ZhouNing
     **/
    public static void checkRouteKey(String routeKey) {
        if (routeKey == null || routeKey.isEmpty()) {
            throw new IllegalArgumentException("routeKey cannot be empty");
        }
        if (routeKey.indexOf('/') >= 0 || routeKey.indexOf('+') >= 0 || routeKey.indexOf('#') >= 0) {
            throw new IllegalArgumentException("routeKey cannot contain topic separators(/), +, # : " + routeKey);
        }
    }

    /**
     * 心跳报文：payload 为发送方的实例标识（mqtt clientId），
     * 供同一 routeKey 下的冲突检测区分实例；调用方从 topic 末段解析 routeKey，不依赖 payload。
     *
     * @author ZhouNing
     **/
    public static MqttMessage heartBeat(String instanceId) {
        MqttMessage mqttMessage = new MqttMessage();
        mqttMessage.setQos(QosType.QOS_EXACTLY_ONCE.type());
        mqttMessage.setRetained(false);
        mqttMessage.setPayload(instanceId.getBytes(StandardCharsets.UTF_8));
        return mqttMessage;
    }

    public static MqttMessage mqttMessage(Object object) {
        MqttMessage mqttMessage = new MqttMessage();
        mqttMessage.setQos(QosType.QOS_EXACTLY_ONCE.type());
        mqttMessage.setRetained(false);
        mqttMessage.setPayload(GsonUtil.toJson(object).getBytes(StandardCharsets.UTF_8));
        return mqttMessage;
    }
}
