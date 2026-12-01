package io.github.springstudent.client.core;

import io.github.springstudent.common.bean.*;
import io.github.springstudent.common.filter.RpcMqttChain;
import io.github.springstudent.common.filter.RpcMqttContext;
import io.github.springstudent.common.filter.RpcMqttResult;
import io.github.springstudent.common.filter.client.ClearContextFilter;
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
 *
 * @author ZhouNing
 **/
public class RpcMqttRemote extends RpcMqttClient {

    private static final Logger logger = LoggerFactory.getLogger(RpcMqttRemote.class);
    private Map<String, Object> exportObjectMap = new ConcurrentHashMap<>();

    private Map<String, Class<?>> exportClassMap = new ConcurrentHashMap<>();

    /** 本提供方的路由键：只订阅 rpc/mqtt/req/{routeKey}，broker 保证仅本提供方收到自己的请求 */
    private String routeKey;

    private ScheduledExecutorService scheduler;

    private ScheduledFuture schedulerFuture;

    private volatile boolean connectFlag;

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
        super.addFilter(new ClientContextFilter(), new ClearContextFilter());
        this.recieveExecutor = ThreadUtils.newBoundedThreadPool(rpcMqttConfig.getRecieveExecutorNums(), new NamedThreadFactory("rpc-mqtt-remote-recive-executor-", true));
        super.connect(rpcMqttConfig);
        // 心跳调度线程设为 daemon，避免销毁流程未触发时残留线程阻止 JVM 退出
        this.scheduler = Executors.newScheduledThreadPool(1, new NamedThreadFactory("rpc-mqtt-remote-heartbeart-", true));
        this.schedulerFuture = scheduler.scheduleWithFixedDelay(() -> {
            try {
                if (connectFlag) {
                    RpcMqttRemote.super.publish(Constants.rpcHeartbeatTopic(routeKey), Constants.heartBeat(routeKey));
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
            // 只订阅自己的请求主题，broker 按 topic 路由，避免收到其它提供方的请求
            super.subscribe(Constants.rpcReqTopic(routeKey));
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
        recieveExecutor.execute(() -> {
            String payload = new String(message.getPayload(), StandardCharsets.UTF_8);
            try {
                RpcMqttReq rpcMqttReq = GsonUtil.toJavaObject(payload, RpcMqttReq.class);
                RpcMqttChain chain = new RpcMqttChain(filters, req -> {
                    Object object = exportObjectMap.get(req.getServiceName());
                    RpcMqttRes rpcMqttRes = new RpcMqttRes();
                    rpcMqttRes.setReqId(req.getReqId());
                    rpcMqttRes.setRouteKey(RpcMqttRemote.this.routeKey);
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
                            } catch (Exception ex) {
                                try {
                                    rpcMqttRes.setMsg("rpc invoke error " + ExceptionUtil.getExceptionMessage(ex));
                                    rpcMqttRes.setCode(Constants.RPC_MQTT_RES_INVOKE_ERROR);
                                } catch (Throwable e) {
                                    logger.error("rpc invoke failed", e);
                                }
                            }
                        }
                    }
                    rpcMqttRes.setRpcMqttContext(RpcMqttContext.getContext());
                    // 回执发布到调用端指定的 reply topic（与提供方身份解耦）；未指定时兜底按本提供方路由键回执
                    String replyTopic = StringUtils.isBlank(req.getReplyTopic()) ? Constants.rpcResTopic(routeKey) : req.getReplyTopic();
                    RpcMqttRemote.super.publish(replyTopic, Constants.mqttMessage(rpcMqttRes));
                    return new RpcMqttResult(CompletableFuture.completedFuture(rpcMqttRes));
                });
                chain.doFilter(rpcMqttReq);
            } catch (Exception e) {
                //couldn't happen
                logger.error("rpc handle receive msg = {} error", payload, e);
            }
        });

    }
}
