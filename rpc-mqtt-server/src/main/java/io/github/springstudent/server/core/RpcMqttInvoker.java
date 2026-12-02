package io.github.springstudent.server.core;

import io.github.springstudent.common.bean.*;
import io.github.springstudent.common.filter.RpcMqttChain;
import io.github.springstudent.common.filter.RpcMqttResult;
import io.github.springstudent.common.filter.server.ServerContextFilter;
import org.apache.commons.lang.StringUtils;
import org.eclipse.paho.client.mqttv3.IMqttActionListener;
import org.eclipse.paho.client.mqttv3.IMqttToken;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * 调用远程服务
 *
 * @author ZhouNing
 **/
public class RpcMqttInvoker extends RpcMqttClient {

    private static final Logger logger = LoggerFactory.getLogger(RpcMqttInvoker.class);
    private long subscribeTime;
    private CountDownLatch initLatch = new CountDownLatch(1);
    private final Map<Long, RpcMqttCall> calls = new ConcurrentHashMap<>(128);
    private final RpcRemoteOnlineManager remoteOnlineManager = new RpcRemoteOnlineManager();

    /** 本调用端实例专属回执主题 rpc/mqtt/res/{prefix}，提供方按请求中的 replyTopic 回执到此 */
    private String replyTopic;

    public void start(RpcMqttConfig rpcMqttConfig) throws MqttException, InterruptedException {
        super.mqttConfig(rpcMqttConfig);
        // 回执主题实例前缀须非空且 topic 安全，据此生成并订阅本实例专属回执主题
        Constants.checkRouteKey(rpcMqttConfig.getReplyTopicPrefix());
        this.replyTopic = Constants.rpcReplyTopic(rpcMqttConfig.getReplyTopicPrefix());
        super.addFilter(new ServerContextFilter());
        this.recieveExecutor = ThreadUtils.newBoundedThreadPool(rpcMqttConfig.getRecieveExecutorNums(), new NamedThreadFactory("rpc-mqtt-invoker-", true));
        this.initLatch = new CountDownLatch(1);
        super.connect(rpcMqttConfig);
        if (!initLatch.await(rpcMqttConfig.getMqttConnectionTimeout(), TimeUnit.SECONDS)) {
            throw new IllegalStateException("init rpcMqttInvoker error,connect timeout");
        }
    }

    public RpcMqttCall call(RpcMqttReq rpcMqttReq) throws Exception {
        checkRpcMqttReq(rpcMqttReq);
        List<String> onlineRemotes = remoteOnlineManager.onlineRemotes();
        while (onlineRemotes.size() == 0) {
            //subscribe gap time rather than a heartbeat period,keep wait and then invoke
            if (System.currentTimeMillis() - subscribeTime <= Constants.RPC_MQTT_HEARTBEAT_TIMEOUT * 1000L) {
                Thread.sleep(1000);
                onlineRemotes = remoteOnlineManager.onlineRemotes();
            } else {
                throw new IllegalStateException("call error,online remote size is zero");
            }
        }
        // 未指定目标时随机选择一个在线提供方；显式指定则校验其在线，保证定点下发。
        // 注意：目标与回执主题只在本次调用内生效，不能留在调用方的 req 上——
        // 否则复用同一个 req 时会被钉死到某台提供方，负载均衡静默失效。
        String routeKey = rpcMqttReq.getRouteKey();
        if (StringUtils.isBlank(routeKey)) {
            routeKey = doSelect(onlineRemotes);
        } else if (!onlineRemotes.contains(routeKey)) {
            throw new IllegalStateException("call error,remote routeKey is offline: " + routeKey);
        }
        // 未显式指定回执主题时，兜底为本调用端实例专属主题（reply-to：回执路由与提供方身份解耦）
        String replyTopic = StringUtils.isBlank(rpcMqttReq.getReplyTopic()) ? this.replyTopic : rpcMqttReq.getReplyTopic();

        String originRouteKey = rpcMqttReq.getRouteKey();
        String originReplyTopic = rpcMqttReq.getReplyTopic();
        try {
            // 调用期间让 filter 也能读到本次调用的目标与回执主题，调用结束后恢复原值
            rpcMqttReq.setRouteKey(routeKey);
            rpcMqttReq.setReplyTopic(replyTopic);
            RpcMqttChain chain = new RpcMqttChain(filters, req -> {
                String topic = Constants.rpcReqTopic(req.getRouteKey());
                MqttMessage message = Constants.mqttMessage(req);
                RpcMqttCall rpcMqttCall = newRpcMqttCall(req);
                // req 已在上面设置 routeKey，按目标提供方请求主题发布
                try {
                    RpcMqttInvoker.this.mqttClient.publish(topic, message, null, new PublishActionListener(req, rpcMqttCall));
                } catch (Exception e) {
                    calls.remove(rpcMqttCall.getReqId(), rpcMqttCall);
                    throw e;
                }
                return new RpcMqttResult(rpcMqttCall);
            });
            return (RpcMqttCall) (chain.doFilter(rpcMqttReq).getResult());
        } finally {
            rpcMqttReq.setRouteKey(originRouteKey);
            rpcMqttReq.setReplyTopic(originReplyTopic);
        }
    }

    private RpcMqttCall newRpcMqttCall(RpcMqttReq rpcMqttReq) {
        RpcMqttCall rpcMqttCall = new RpcMqttCall(rpcMqttReq.getTimeout(), rpcMqttReq.getReqId());
        calls.put(rpcMqttReq.getReqId(), rpcMqttCall);
        return rpcMqttCall;
    }

    private RpcMqttCall removeFuture(long id) {
        return calls.remove(id);
    }

    private void checkRpcMqttReq(RpcMqttReq rpcMqttReq) {
        if (StringUtils.isEmpty(rpcMqttReq.getServiceName())) {
            throw new IllegalArgumentException("rpc mqtt serviceName cannot be null");
        }
        if (StringUtils.isEmpty(rpcMqttReq.getMethodName())) {
            throw new IllegalArgumentException("rpc mqtt methodName cannot be null");
        }
    }

    /** 从形如 rpc/mqtt/heartbeat/{routeKey} 的 topic 末段解析路由键 */
    private String routeKeyOf(String topic) {
        int idx = topic.lastIndexOf('/');
        return idx >= 0 ? topic.substring(idx + 1) : topic;
    }

    protected String doSelect(List<String> onlineRemotes) {
        int length = onlineRemotes.size();
        return onlineRemotes.get(ThreadLocalRandom.current().nextInt(length));
    }

    public List<String> onlineRemotes() {
        return remoteOnlineManager.onlineRemotes();
    }

    @Override
    public void connectComplete(boolean reconnect, String serverURI) {
        try {
            //connect succes then subscribe：本实例回执主题 + 全部提供方心跳（按 routeKey 通配）
            super.subscribe(new String[]{replyTopic, Constants.rpcHeartbeatTopicFilter()});
            subscribeTime = System.currentTimeMillis();
            //let start method continue
            if (initLatch.getCount() > 0) {
                initLatch.countDown();
            }
        } catch (MqttException e) {
            logger.error("subscribe error", e);
        }
    }

    @Override
    public void destroy() throws MqttException {
        // 先结束在途调用：calls 清空后，超时任务也取不到 future，调用方会一直阻塞到自己的超时
        // （无参 get() 则是永久阻塞），所以这里必须主动唤醒
        for (Long reqId : calls.keySet()) {
            RpcMqttCall call = calls.remove(reqId);
            if (call != null) {
                call.completeExceptionally(new IllegalStateException("rpc mqtt invoker is destroyed, reqId = " + reqId));
            }
        }
        remoteOnlineManager.clear();
        super.destroy();
    }

    @Override
    public void messageArrived(String topic, MqttMessage message) throws Exception {
        recieveExecutor.execute(() -> {
            String payload = new String(message.getPayload(), StandardCharsets.UTF_8);
            try {
                if (topic.startsWith(Constants.RPC_MQTT_HEARTBEAT_TOPIC + "/")) {
                    //心跳：routeKey 从 topic 末段解析（rpc/mqtt/heartbeat/{routeKey}）
                    remoteOnlineManager.heartBeat(routeKeyOf(topic));
                } else if (topic.startsWith(Constants.RPC_MQTT_RES_TOPIC + "/")) {
                    //回执：按 reqId 分发到对应调用，同时用来源 routeKey 刷新在线状态
                    RpcMqttRes rpcMqttRes = GsonUtil.toJavaObject(payload, RpcMqttRes.class);
                    remoteOnlineManager.heartBeat(rpcMqttRes.getRouteKey());
                    RpcMqttCall call = removeFuture(rpcMqttRes.getReqId());
                    if (call != null) {
                        call.complete(rpcMqttRes);
                    }
                }
            } catch (Exception e) {
                logger.error("handle receive msg={} error", payload, e);
            }
        });
    }

    class PublishActionListener implements IMqttActionListener {

        private final RpcMqttReq rpcMqttReq;

        private final RpcMqttCall rpcMqttCall;

        PublishActionListener(RpcMqttReq rpcMqttReq, RpcMqttCall rpcMqttCall) {
            this.rpcMqttReq = rpcMqttReq;
            this.rpcMqttCall = rpcMqttCall;
        }

        @Override
        public void onSuccess(IMqttToken asyncActionToken) {
            rpcMqttCall.startTimeout(RpcMqttInvoker.this::removeFuture);
        }

        @Override
        public void onFailure(IMqttToken asyncActionToken, Throwable exception) {
            RpcMqttCall call = removeFuture(rpcMqttReq.getReqId());
            if (call != null) {
                RpcMqttRes response = new RpcMqttRes();
                response.setReqId(rpcMqttReq.getReqId());
                response.setMsg(ExceptionUtil.getExceptionMessage(exception));
                response.setCode(Constants.RPC_MQTT_RES_PUBLISH_ERROR);
                call.complete(response);
            }
        }
    }
}
