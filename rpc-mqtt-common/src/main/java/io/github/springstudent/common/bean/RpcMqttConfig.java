package io.github.springstudent.common.bean;


/**
 * mqtt封装，按需配置
 * @author zhouning
 */
public class RpcMqttConfig {

    private String mqttBrokerAddress;

    private String mqttClientId;

    /** 路由键（RpcMqttRemote 使用）：本服务提供方在 RPC 总线中的地址，订阅 rpc/mqtt/req/{routeKey}，不透明标识，可为任意自定义目标 */
    private String routeKey;

    /** 回执主题实例前缀（RpcMqttInvoker 使用）：生成并订阅实例专属回执主题 rpc/mqtt/res/{prefix}，多实例互不冲突 */
    private String replyTopicPrefix;

    private Integer mqttConnectionTimeout;

    private Integer mqttKeepAliveInterval;

    private String mqttUsername;

    private String mqttPassword;

    private String mqttFilePersistDir;

    private Integer recieveExecutorNums;

    public String getMqttBrokerAddress() {
        return mqttBrokerAddress;
    }

    public void setMqttBrokerAddress(String mqttBrokerAddress) {
        this.mqttBrokerAddress = mqttBrokerAddress;
    }

    public String getMqttClientId() {
        return mqttClientId;
    }

    public void setMqttClientId(String mqttClientId) {
        this.mqttClientId = mqttClientId;
    }

    public String getRouteKey() {
        return routeKey;
    }

    public void setRouteKey(String routeKey) {
        this.routeKey = routeKey;
    }

    public String getReplyTopicPrefix() {
        return replyTopicPrefix;
    }

    public void setReplyTopicPrefix(String replyTopicPrefix) {
        this.replyTopicPrefix = replyTopicPrefix;
    }

    public Integer getMqttConnectionTimeout() {
        return mqttConnectionTimeout;
    }

    public void setMqttConnectionTimeout(Integer mqttConnectionTimeout) {
        this.mqttConnectionTimeout = mqttConnectionTimeout;
    }

    public Integer getMqttKeepAliveInterval() {
        return mqttKeepAliveInterval;
    }

    public void setMqttKeepAliveInterval(Integer mqttKeepAliveInterval) {
        this.mqttKeepAliveInterval = mqttKeepAliveInterval;
    }

    public String getMqttUsername() {
        return mqttUsername;
    }

    public void setMqttUsername(String mqttUsername) {
        this.mqttUsername = mqttUsername;
    }

    public String getMqttPassword() {
        return mqttPassword;
    }

    public void setMqttPassword(String mqttPassword) {
        this.mqttPassword = mqttPassword;
    }

    public String getMqttFilePersistDir() {
        return mqttFilePersistDir;
    }

    public void setMqttFilePersistDir(String mqttFilePersistDir) {
        this.mqttFilePersistDir = mqttFilePersistDir;
    }

    public Integer getRecieveExecutorNums() {
        return recieveExecutorNums;
    }

    public void setRecieveExecutorNums(Integer recieveExecutorNums) {
        this.recieveExecutorNums = recieveExecutorNums;
    }
}
