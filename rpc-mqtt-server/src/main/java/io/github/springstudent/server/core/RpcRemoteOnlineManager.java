package io.github.springstudent.server.core;

import io.github.springstudent.common.bean.Constants;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 管理远程服务的在离线状态
 * @author ZhouNing
 **/
public class RpcRemoteOnlineManager {

    private final Map<String, Long> remoteHeartbeatMap = new ConcurrentHashMap<>();

    public void heartBeat(String routeKey) {
        if (routeKey == null) {
            return;
        }
        remoteHeartbeatMap.put(routeKey, System.currentTimeMillis());
    }

    public List<String> onlineRemotes() {
        List<String> result = new ArrayList<>();
        long now = System.currentTimeMillis();
        remoteHeartbeatMap.forEach((routeKey, heartbeatAt) -> {
            if ((now - heartbeatAt) <= Constants.RPC_MQTT_HEARTBEAT_TIMEOUT * 1.2 * 1000L) {
                result.add(routeKey);
            } else {
                remoteHeartbeatMap.remove(routeKey, heartbeatAt);
            }
        });
        return result;
    }

    public void clear() {
        remoteHeartbeatMap.clear();
    }
}
