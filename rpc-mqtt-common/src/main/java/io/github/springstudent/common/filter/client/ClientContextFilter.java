package io.github.springstudent.common.filter.client;

import io.github.springstudent.common.bean.RpcMqttReq;
import io.github.springstudent.common.filter.RpcMqttChain;
import io.github.springstudent.common.filter.RpcMqttContext;
import io.github.springstudent.common.filter.RpcMqttFilter;
import io.github.springstudent.common.filter.RpcMqttResult;

/**
 * 把请求携带的上下文绑定到当前线程（服务提供方一侧）。
 * <p>
 * 绑定与恢复都在本 filter 内部完成：链路上任何 filter 直接返回结果、不再调用
 * {@link RpcMqttChain#doFilter} 时，finally 里的恢复照样执行，不会把上下文残留在
 * 复用的接收线程上（跨请求串数据）。
 * <p>
 * 这里选择"恢复"而不是"清空"：业务方法里再发起一次 RPC 时，内层退出后外层上下文
 * 仍然有效；直接清空会让外层后续代码读到空的上下文。
 *
 * @author ZhouNing
 * @date 2025/7/29 8:52
 **/
public class ClientContextFilter implements RpcMqttFilter {

    @Override
    public RpcMqttResult invoke(RpcMqttReq rpcMqttReq, RpcMqttChain chain) throws Exception {
        RpcMqttContext previous = RpcMqttContext.getContext();
        RpcMqttContext requestContext = rpcMqttReq.getRpcMqttContext();
        try {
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
