package io.github.springstudent.common.bean;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 请求参数
 *
 * @author ZhouNing
 * @date
 **/
public class RpcMqttReq extends RpcMqttPayLoad {

    private static final AtomicLong CALL_ID;

    private String serviceName;

    private String methodName;

    private List<String> args;

    private int timeout;

    /** 回执主题：由调用端生成（实例专属），提供方照此发布响应，回执路由与提供方身份解耦 */
    private String replyTopic;

    static {
        CALL_ID = new AtomicLong(ThreadLocalRandom.current().nextLong());
    }

    public RpcMqttReq() {
        this.reqId = CALL_ID.getAndIncrement();
        this.timeout = Constants.RPC_MQTT_REQUEST_TIMEOUT * 1000;
    }

    public long getReqId() {
        return reqId;
    }

    public void setReqId(long reqId) {
        this.reqId = reqId;
    }

    public String getServiceName() {
        return serviceName;
    }

    public void setServiceName(String serviceName) {
        this.serviceName = serviceName;
    }

    public void setServiceName(Class<?> serviceClss) {
        this.serviceName = serviceClss.getSimpleName();
    }

    public String getMethodName() {
        return methodName;
    }

    public void setMethodName(String methodName) {
        this.methodName = methodName;
    }

    public void setMethodName(Method method) {
        this.methodName = method.getName();
    }

    public List<String> getArgs() {
        return args;
    }

    public void addArg(Object jsonArg) {
        if (args == null || args.isEmpty()) {
            args = new ArrayList<>();
        }
        if (jsonArg instanceof String) {
            args.add((String) jsonArg);
        } else {
            args.add(GsonUtil.toJson(jsonArg));
        }
    }

    public String getReplyTopic() {
        return replyTopic;
    }

    public void setReplyTopic(String replyTopic) {
        this.replyTopic = replyTopic;
    }

    public int getTimeout() {
        return timeout;
    }

    public void setTimeout(int timeout) {
        if (timeout <= 0) {
            throw new IllegalArgumentException("rpc mqtt timeout must be positive");
        }
        this.timeout = timeout;
    }

}
