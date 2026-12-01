package io.github.springstudent.common.filter.server;

import io.github.springstudent.common.bean.RpcMqttReq;
import io.github.springstudent.common.filter.RpcMqttChain;
import io.github.springstudent.common.filter.RpcMqttContext;
import io.github.springstudent.common.filter.RpcMqttFilter;
import io.github.springstudent.common.filter.RpcMqttResult;

/**
 * 把调用方线程的上下文透传进请求，并绑定到当前线程（服务调用方一侧）。
 * <p>
 * 与 {@code ClientContextFilter} 一样，绑定与恢复都由本 filter 的 finally 负责：
 * 即使后续 filter 短路返回，也不会在线程池线程上残留上下文。退出时恢复进入前的
 * 上下文，保证嵌套调用（业务方法里继续发起 RPC）时外层上下文不丢失。
 *
 * @author ZhouNing
 * @date 2025/7/29 8:52
 **/
public class ServerContextFilter implements RpcMqttFilter {

    @Override
    public RpcMqttResult invoke(RpcMqttReq rpcMqttReq, RpcMqttChain chain) throws Exception {
        RpcMqttContext previous = RpcMqttContext.getContext();
        RpcMqttContext requestContext = rpcMqttReq.getRpcMqttContext();
        try {
            // 调用方当前线程的上下文随请求透传给服务提供方
            requestContext.setAttributes(previous.getAttributes());
            requestContext.setData(previous.getData());
            RpcMqttContext.setContext(requestContext);
            return chain.doFilter(rpcMqttReq);
        } finally {
            RpcMqttContext.setContext(previous);
        }
    }

    @Override
    public int getOrder() {
        return Integer.MIN_VALUE;
    }
}
