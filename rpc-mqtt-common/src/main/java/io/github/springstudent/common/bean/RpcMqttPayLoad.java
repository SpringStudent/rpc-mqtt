package io.github.springstudent.common.bean;

import io.github.springstudent.common.filter.RpcMqttContext;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * mqtt消息载荷
 *
 * @author ZhouNing
 **/
public abstract class RpcMqttPayLoad {
    protected long reqId;

    /** 路由键：请求指定目标服务提供方，响应携带来源提供方 */
    protected String routeKey;

    /**
     * 上下文属性，随请求/响应报文一起序列化传输。
     * <p>
     * 服务提供方在业务方法里往 {@link RpcMqttContext} 写入的内容，会随响应回传给调用方，
     * 因此这里只应放<strong>可被 JSON 序列化</strong>的对象（字符串、数字、Map/List、普通
     * JavaBean）：放入数据源、连接、框架内部对象等会导致发布响应时序列化失败，整个调用
     * 退化成 invoke error。
     */
    protected Map<String, Object> attributes = new ConcurrentHashMap<String, Object>(4);

    protected Object data;

    protected transient RpcMqttContext rpcMqttContext;

    public long getReqId() {
        return reqId;
    }

    public void setReqId(long reqId) {
        this.reqId = reqId;
    }

    public String getRouteKey() {
        return routeKey;
    }

    public void setRouteKey(String routeKey) {
        this.routeKey = routeKey;
    }

    public RpcMqttContext getRpcMqttContext() {
        if (rpcMqttContext == null) {
            rpcMqttContext = new RpcMqttContext(attributes, data, value -> this.data = value);
        }
        return rpcMqttContext;
    }

    public void setRpcMqttContext(RpcMqttContext rpcMqttContext) {
        if (rpcMqttContext != null) {
            // 传入的上下文可能直接复用本对象的 attributes（同一个 Map 实例，例如
            // payload.setRpcMqttContext(payload.getRpcMqttContext())）：先 clear 再 putAll
            // 自己会把数据全部清空，这里必须判掉。
            if (rpcMqttContext.getAttributes() != this.attributes) {
                this.attributes.clear();
                this.attributes.putAll(rpcMqttContext.getAttributes());
            }
            this.data = rpcMqttContext.getData();
        }
        this.rpcMqttContext = new RpcMqttContext(attributes, data, value -> this.data = value);
    }

    public Map<String, Object> getAttributes() {
        return attributes;
    }

    public Object getData() {
        return data;
    }

}
