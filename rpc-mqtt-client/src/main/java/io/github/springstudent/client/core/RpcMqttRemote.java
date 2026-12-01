package io.github.springstudent.client.core;

import io.github.springstudent.common.bean.*;
import io.github.springstudent.common.filter.RpcMqttChain;
import io.github.springstudent.common.filter.RpcMqttContext;
import io.github.springstudent.common.filter.RpcMqttResult;
import io.github.springstudent.common.filter.client.ClientContextFilter;
import org.apache.commons.lang.StringUtils;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.*;

/**
 * mqtt远端服务
 * <p>
 * 约定：{@code routeKey} 在 RPC 总线内必须<strong>全局唯一</strong>。MQTT 会把同一个 topic 的消息
 * 复制投递给所有订阅者，若多个提供方共用同一个 routeKey，一次请求会被它们全部执行（副作用重复），
 * 调用方只会采用最先到达的那份回执。框架无法在协议层阻止这种重复，只能在检测到冲突时告警。
 *
 * @author ZhouNing
 **/
public class RpcMqttRemote extends RpcMqttClient {

    private static final Logger logger = LoggerFactory.getLogger(RpcMqttRemote.class);

    /** 同一 routeKey 冲突告警的节流间隔（毫秒） */
    private static final long CONFLICT_LOG_INTERVAL = 60_000L;

    private Map<String, Object> exportObjectMap = new ConcurrentHashMap<>();

    private Map<String, Class<?>> exportClassMap = new ConcurrentHashMap<>();

    /** 本提供方的路由键：只订阅 rpc/mqtt/req/{routeKey}，broker 保证仅本提供方收到自己的请求 */
    private String routeKey;

    private ScheduledExecutorService scheduler;

    private ScheduledFuture schedulerFuture;

    private volatile boolean connectFlag;

    /** 上次输出 routeKey 冲突告警的时间，避免每个心跳周期刷一条错误日志 */
    private volatile long lastConflictLogAt;

    public void start(RpcMqttConfig rpcMqttConfig, List<Class<?>> classList, RpcExportFactory rpcExportFactory) throws MqttException {
        if (classList == null || classList.size() == 0) {
            throw new IllegalArgumentException("export class cannot be empty");
        }
        if (rpcExportFactory == null) {
            throw new IllegalArgumentException("rpcExportFactory cann't be null");
        }
        // 路由键非空且 topic 安全，据此订阅 rpc/mqtt/req/{routeKey}
        Constants.checkRouteKey(rpcMqttConfig.getRouteKey());
        this.routeKey = rpcMqttConfig.getRouteKey();
        for (Class clss : classList) {
            exportObjectMap.put(clss.getSimpleName(), rpcExportFactory.getExport(clss));
            exportClassMap.put(clss.getSimpleName(), clss);
        }
        super.mqttConfig(rpcMqttConfig);
        // 上下文的绑定与恢复都由 ClientContextFilter 自己负责，无需再挂链尾的 ClearContextFilter
        super.addFilter(new ClientContextFilter());
        this.recieveExecutor = ThreadUtils.newBoundedThreadPool(rpcMqttConfig.getRecieveExecutorNums(), new NamedThreadFactory("rpc-mqtt-remote-recive-executor-", true));
        super.connect(rpcMqttConfig);
        // 心跳调度线程设为 daemon，避免销毁流程未触发时残留线程阻止 JVM 退出
        this.scheduler = Executors.newScheduledThreadPool(1, new NamedThreadFactory("rpc-mqtt-remote-heartbeart-", true));
        this.schedulerFuture = scheduler.scheduleWithFixedDelay(() -> {
            try {
                if (connectFlag) {
                    // 心跳 payload 用实例标识（mqtt clientId）而不是 routeKey，供同 routeKey 的冲突检测区分实例
                    RpcMqttRemote.super.publish(Constants.rpcHeartbeatTopic(routeKey), Constants.heartBeat(clientId));
                } else {
                    logger.info("publish ignore,mqtt client hasn't connected");
                }
            } catch (Exception e) {
                logger.error("publish heartbeat error", e);
            }
        }, 1, Constants.RPC_MQTT_HEARTBEAT_TIMEOUT, TimeUnit.SECONDS);
    }

    @Override
    public void destroy() throws MqttException {
        if (schedulerFuture != null) {
            schedulerFuture.cancel(true);
        }
        ThreadUtils.shutdownThreadPool(scheduler);
        // 关闭接收线程池并断开/关闭 MQTT 连接，避免残留线程阻止进程退出、心跳继续上报
        super.destroy();
    }

    @Override
    public void connectComplete(boolean reconnect, String serverURI) {
        try {
            // 只订阅自己的请求主题，broker 按 topic 路由，避免收到其它提供方的请求；
            // 同时订阅自己的心跳主题，用于发现"同一 routeKey 被多个实例占用"
            super.subscribe(new String[]{Constants.rpcReqTopic(routeKey), Constants.rpcHeartbeatTopic(routeKey)});
            connectFlag = true;
        } catch (MqttException e) {
            logger.error("subscribe error", e);

        }
    }

    @Override
    public void connectionLost(Throwable cause) {
        connectFlag = false;
    }

    @Override
    public void messageArrived(String topic, MqttMessage message) throws Exception {
        String payload = new String(message.getPayload(), StandardCharsets.UTF_8);
        if (topic.startsWith(Constants.RPC_MQTT_HEARTBEAT_TOPIC + "/")) {
            checkRouteKeyConflict(payload);
            return;
        }
        recieveExecutor.execute(() -> handleRequest(payload));
    }

    /**
     * 心跳 payload 是本实例的 mqtt clientId。收到不是自己的心跳，说明有另一个实例订阅了
     * 同一个 routeKey，请求会被重复执行，这里只告警（无法在协议层阻止）。
     */
    private void checkRouteKeyConflict(String instanceId) {
        if (instanceId == null || instanceId.equals(clientId)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastConflictLogAt < CONFLICT_LOG_INTERVAL) {
            return;
        }
        lastConflictLogAt = now;
        logger.error("routeKey '{}' is used by more than one provider (this clientId={}, other clientId={}). "
                        + "MQTT delivers every request to all subscribers of the same topic, so the request will be executed "
                        + "more than once. Keep routeKey unique for each provider.",
                routeKey, clientId, instanceId);
    }

    private void handleRequest(String payload) {
        RpcMqttReq rpcMqttReq;
        try {
            rpcMqttReq = GsonUtil.toJavaObject(payload, RpcMqttReq.class);
        } catch (Throwable t) {
            // 报文都解析不出来时拿不到 reqId/replyTopic，无法回执，只能记录；调用方按自己的超时结束
            logger.error("rpc can not parse request msg = {}", payload, t);
            return;
        }
        if (rpcMqttReq == null) {
            logger.error("rpc request msg is empty = {}", payload);
            return;
        }
        try {
            RpcMqttChain chain = new RpcMqttChain(filters, this::invoke);
            chain.doFilter(rpcMqttReq);
        } catch (Throwable t) {
            // Error（例如返回值序列化时的 StackOverflowError）不能让它在工作线程上逃逸：
            // 那会打死线程池里的线程、并让调用方一直等到超时。这里补一条失败回执。
            logger.error("rpc handle request error, payload = {}", payload, t);
            publishErrorReply(rpcMqttReq, t);
        }
    }

    private RpcMqttResult invoke(RpcMqttReq req) throws Exception {
        RpcMqttRes rpcMqttRes = new RpcMqttRes();
        rpcMqttRes.setReqId(req.getReqId());
        rpcMqttRes.setRouteKey(routeKey);
        // serviceName 为空时直接走"服务不存在"，避免 ConcurrentHashMap.get(null) 抛 NPE
        Object object = req.getServiceName() == null ? null : exportObjectMap.get(req.getServiceName());
        if (object == null) {
            rpcMqttRes.setCode(Constants.RPC_MQTT_RES_SERVICE_NOT_FOUND);
            rpcMqttRes.setMsg("rpc can not find serviceName = " + req.getServiceName());
        } else {
            Class<?> clss = exportClassMap.get(req.getServiceName());
            Method[] methods = clss.getMethods();
            Arrays.sort(methods, Comparator.comparing(Method::toGenericString));
            Method method = null;
            List<Object> args = null;
            int matchCount = 0;
            for (Method md : methods) {
                //methodName equals and param length equals
                if (md.getName().equals(req.getMethodName()) && md.getParameterCount() == Optional.ofNullable(req.getArgs()).orElseGet(ArrayList::new).size()) {
                    List<Object> argValues = new ArrayList<>();
                    boolean paramMatch = true;
                    Type[] paramTypes = md.getGenericParameterTypes();
                    if (paramTypes.length > 0) {
                        for (int i = 0; i < paramTypes.length; i++) {
                            Type pt = paramTypes[i];
                            String ps = req.getArgs().get(i);
                            try {
                                // 参数类型是 String 时，addArg 原样存入的就是字符串本身
                                // （普通串或 JSON 文本），再走 fromJson 会把对象文本当字符串
                                // 字面量解析、抛 BEGIN_OBJECT，这里直接透传原值。
                                argValues.add(pt == String.class ? ps : GsonUtil.toJavaObject(ps, pt));
                            } catch (Exception e) {
                                paramMatch = false;
                                break;
                            }
                        }
                    }
                    if (paramMatch) {
                        matchCount++;
                        method = md;
                        args = argValues;
                    }
                }
            }
            if (method == null || matchCount > 1) {
                rpcMqttRes.setCode(Constants.RPC_MQTT_RES_METHOD_NOT_FOUND);
                if (matchCount > 1) {
                    rpcMqttRes.setMsg("rpc find ambiguous methodName = " + req.getServiceName() + "." + req.getMethodName());
                } else {
                    rpcMqttRes.setMsg("rpc can not find methodName = " + req.getServiceName() + "." + req.getMethodName());
                }
            } else {
                rpcMqttRes.setCode(Constants.RPC_MQTT_RES_OK);
                try {
                    rpcMqttRes.setResult(GsonUtil.toJson(method.invoke(object, args != null ? args.toArray() : new Object[]{})));
                } catch (Throwable ex) {
                    // 业务异常、返回值不可序列化（含 Error）都在这里收敛成失败回执，不再向外抛
                    rpcMqttRes.setResult(null);
                    rpcMqttRes.setMsg("rpc invoke error " + ExceptionUtil.getExceptionMessage(ex));
                    rpcMqttRes.setCode(Constants.RPC_MQTT_RES_INVOKE_ERROR);
                }
            }
        }
        rpcMqttRes.setRpcMqttContext(RpcMqttContext.getContext());
        publishReply(req, rpcMqttRes);
        return new RpcMqttResult(CompletableFuture.completedFuture(rpcMqttRes));
    }

    /**
     * 回执发布到调用端指定的 reply topic（与提供方身份解耦）；未指定时兜底按本提供方路由键回执
     */
    private void publishReply(RpcMqttReq req, RpcMqttRes rpcMqttRes) throws MqttException {
        String replyTopic = StringUtils.isBlank(req.getReplyTopic()) ? Constants.rpcResTopic(routeKey) : req.getReplyTopic();
        super.publish(replyTopic, Constants.mqttMessage(rpcMqttRes));
    }

    /** 兜底回执：处理过程中抛出未预期异常（含 Error）时也要给调用方一个明确结果，而不是让它等到超时 */
    private void publishErrorReply(RpcMqttReq req, Throwable t) {
        try {
            RpcMqttRes rpcMqttRes = new RpcMqttRes();
            rpcMqttRes.setReqId(req.getReqId());
            rpcMqttRes.setRouteKey(routeKey);
            rpcMqttRes.setCode(Constants.RPC_MQTT_RES_INVOKE_ERROR);
            rpcMqttRes.setMsg("rpc invoke error " + ExceptionUtil.getExceptionMessage(t));
            publishReply(req, rpcMqttRes);
        } catch (Throwable e) {
            logger.error("rpc publish error reply failed, reqId = {}", req.getReqId(), e);
        }
    }
}
