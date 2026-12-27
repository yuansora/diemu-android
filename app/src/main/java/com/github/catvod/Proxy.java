package com.github.catvod;

/** d17：插件本地代理端口（:spider 进程里的 127.0.0.1 小服务，见 SpiderProxyServer）。 */
public class Proxy {

    private static volatile int port = -1;

    public static void set(int port) {
        Proxy.port = port;
    }

    public static int getPort() {
        return port;
    }

    public static String getUrl() {
        return getUrl(true);
    }

    /** 只给本机地址：插件代理不对局域网开放。 */
    public static String getUrl(boolean local) {
        return "http://127.0.0.1:" + port + "/proxy";
    }
}
