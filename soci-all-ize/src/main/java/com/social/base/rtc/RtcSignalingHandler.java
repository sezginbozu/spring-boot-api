package com.social.base.rtc;

import dev.onvoid.webrtc.*;
import dev.onvoid.webrtc.media.audio.HeadlessAudioDeviceModule;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class RtcSignalingHandler extends TextWebSocketHandler {
    private static final Logger log = LoggerFactory.getLogger(RtcSignalingHandler.class);
    private static final int MAX_PEERS = 32;
    private static final int MAX_DATA_BYTES = 4096;

    // Serialize native calls and WebSocket sends. Native callbacks only enqueue work.
    private final ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1);
    private final Map<String, Peer> peers = new HashMap<>();
    private HeadlessAudioDeviceModule audio;
    private PeerConnectionFactory factory;

    @Override
    public void afterConnectionEstablished(WebSocketSession socket) {
        socket.setTextMessageSizeLimit(64 * 1024);
        executor.execute(() -> {
            if (peers.size() >= MAX_PEERS) {
                closeSocket(socket, CloseStatus.POLICY_VIOLATION);
                return;
            }
            Peer peer = new Peer(socket);
            peers.put(socket.getId(), peer);
            peer.timeout = executor.schedule(() -> peer.close(CloseStatus.POLICY_VIOLATION),
                    30, TimeUnit.SECONDS);
        });
    }

    @Override
    protected void handleTextMessage(WebSocketSession socket, TextMessage message) {
        executor.execute(() -> {
            Peer peer = peers.get(socket.getId());
            if (peer != null) {
                peer.acceptOffer(message.getPayload());
            }
        });
    }

    @Override
    public void afterConnectionClosed(WebSocketSession socket, CloseStatus status) {
        cleanup(socket);
    }

    @Override
    public void handleTransportError(WebSocketSession socket, Throwable error) {
        cleanup(socket);
    }

    private void cleanup(WebSocketSession socket) {
        if (!executor.isShutdown()) {
            executor.execute(() -> {
                Peer peer = peers.get(socket.getId());
                if (peer != null) {
                    peer.close(CloseStatus.NORMAL);
                }
            });
        }
    }

    private static void closeSocket(WebSocketSession socket, CloseStatus status) {
        try {
            if (socket.isOpen()) {
                socket.close(status);
            }
        } catch (IOException error) {
            log.debug("WebSocket close failed", error);
        }
    }

    @PreDestroy
    public void destroy() throws Exception {
        executor.submit(() -> {
            for (Peer peer : peers.values().toArray(Peer[]::new)) {
                peer.close(CloseStatus.GOING_AWAY);
            }
            if (factory != null) {
                factory.dispose();
            }
            if (audio != null) {
                audio.dispose();
            }
        }).get(10, TimeUnit.SECONDS);
        executor.shutdownNow();
    }

    private final class Peer implements PeerConnectionObserver {
        private final WebSocketSession socket;
        private RTCPeerConnection connection;
        private RTCDataChannel channel;
        private ScheduledFuture<?> timeout;
        private boolean closed;
        private boolean localDescriptionSet;
        private boolean answerSent;
        private boolean greeted;

        private Peer(WebSocketSession socket) {
            this.socket = socket;
        }

        private void acceptOffer(String offer) {
            if (connection != null || !offer.startsWith("v=0") || !offer.contains("\nm=application ")) {
                close(CloseStatus.BAD_DATA);
                return;
            }
            try {
                if (factory == null) {
                    audio = new HeadlessAudioDeviceModule();
                    factory = new PeerConnectionFactory(audio);
                }
                connection = factory.createPeerConnection(new RTCConfiguration(), this);
                connection.setRemoteDescription(new RTCSessionDescription(RTCSdpType.OFFER, offer),
                        descriptionCallback(this::createAnswer));
            } catch (RuntimeException | LinkageError error) {
                log.warn("WebRTC setup failed", error);
                close(CloseStatus.SERVER_ERROR);
            }
        }

        private void createAnswer() {
            connection.createAnswer(new RTCAnswerOptions(), new CreateSessionDescriptionObserver() {
                @Override
                public void onSuccess(RTCSessionDescription description) {
                    dispatch(() -> connection.setLocalDescription(description, descriptionCallback(() -> {
                        localDescriptionSet = true;
                        sendAnswerIfReady();
                    })));
                }

                @Override
                public void onFailure(String error) {
                    negotiationFailed(error);
                }
            });
        }

        private SetSessionDescriptionObserver descriptionCallback(Runnable success) {
            return new SetSessionDescriptionObserver() {
                @Override
                public void onSuccess() {
                    dispatch(success);
                }

                @Override
                public void onFailure(String error) {
                    negotiationFailed(error);
                }
            };
        }

        private void negotiationFailed(String error) {
            dispatch(() -> {
                log.debug("WebRTC negotiation failed: {}", error);
                close(CloseStatus.BAD_DATA);
            });
        }

        @Override
        public void onIceCandidate(RTCIceCandidate candidate) {
            // This demo sends complete SDP with candidates after ICE gathering.
        }

        @Override
        public void onIceGatheringChange(RTCIceGatheringState state) {
            if (state == RTCIceGatheringState.COMPLETE) {
                dispatch(this::sendAnswerIfReady);
            }
        }

        private void sendAnswerIfReady() {
            if (!localDescriptionSet || answerSent
                    || connection.getIceGatheringState() != RTCIceGatheringState.COMPLETE) {
                return;
            }
            try {
                socket.sendMessage(new TextMessage(connection.getLocalDescription().sdp));
                answerSent = true;
            } catch (IOException error) {
                close(CloseStatus.SERVER_ERROR);
            }
        }

        @Override
        public void onConnectionChange(RTCPeerConnectionState state) {
            if (state == RTCPeerConnectionState.FAILED || state == RTCPeerConnectionState.CLOSED) {
                dispatch(() -> close(CloseStatus.SERVER_ERROR));
            }
        }

        @Override
        public void onDataChannel(RTCDataChannel incoming) {
            executor.execute(() -> {
                if (closed || channel != null || !"app-data".equals(incoming.getLabel())) {
                    incoming.close();
                    incoming.dispose();
                    return;
                }
                channel = incoming;
                incoming.registerObserver(new RTCDataChannelObserver() {
                    @Override
                    public void onBufferedAmountChange(long previousAmount) {
                    }

                    @Override
                    public void onStateChange() {
                        dispatch(Peer.this::channelStateChanged);
                    }

                    @Override
                    public void onMessage(RTCDataChannelBuffer message) {
                        if (message.binary || message.data.remaining() > MAX_DATA_BYTES) {
                            dispatch(() -> close(CloseStatus.BAD_DATA));
                            return;
                        }
                        // Copy the bytes while the native callback owns the buffer.
                        String text = StandardCharsets.UTF_8.decode(message.data.duplicate()).toString();
                        dispatch(() -> send("Echo: " + text));
                    }
                });
                channelStateChanged();
            });
        }

        private void channelStateChanged() {
            if (channel.getState() == RTCDataChannelState.OPEN && !greeted) {
                greeted = true;
                timeout.cancel(false);
                send("Connected to Spring Boot.");
            } else if (channel.getState() == RTCDataChannelState.CLOSED) {
                close(CloseStatus.NORMAL);
            }
        }

        private void send(String text) {
            if (channel.getState() != RTCDataChannelState.OPEN) {
                return;
            }
            if (channel.getBufferedAmount() > 64 * 1024) {
                close(CloseStatus.POLICY_VIOLATION);
                return;
            }
            try {
                channel.send(new RTCDataChannelBuffer(
                        ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8)), false));
            } catch (Exception error) {
                log.debug("Data channel send failed", error);
                close(CloseStatus.SERVER_ERROR);
            }
        }

        private void dispatch(Runnable work) {
            if (!executor.isShutdown()) {
                executor.execute(() -> {
                    if (!closed) {
                        try {
                            work.run();
                        } catch (RuntimeException error) {
                            log.warn("WebRTC peer operation failed", error);
                            close(CloseStatus.SERVER_ERROR);
                        }
                    }
                });
            }
        }

        private void close(CloseStatus status) {
            if (closed) {
                return;
            }
            closed = true;
            peers.remove(socket.getId());
            timeout.cancel(false);
            if (channel != null) {
                channel.unregisterObserver();
                channel.close();
                channel.dispose();
            }
            if (connection != null) {
                connection.close();
            }
            closeSocket(socket, status);
        }
    }
}
