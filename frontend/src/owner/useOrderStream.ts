import { useEffect, useRef, useState } from 'react';
import { isFatalStreamError, openOrderStream } from '../api/orderStream';
import type { OwnerOrderEvent } from '../api/types';
import { OrderStreamController, type StreamStatus } from './orderStreamController';

interface Callbacks {
  onEvent: (event: OwnerOrderEvent) => void;
  /** 주기 조회와 재연결 때 목록을 다시 받는다 */
  onRefresh: () => void;
}

/**
 * ownerId가 있는 동안만 연결하고, 다른 계정으로 바뀌면 새로 연결한다.
 * 콜백이 바뀌어도 연결은 다시 만들지 않는다
 */
export function useOrderStream(ownerId: number | null, callbacks: Callbacks): StreamStatus | null {
  const [status, setStatus] = useState<StreamStatus | null>(null);
  const latest = useRef(callbacks);
  latest.current = callbacks;

  useEffect(() => {
    if (ownerId === null) {
      setStatus(null);
      return;
    }
    const controller = new OrderStreamController({
      connect: openOrderStream,
      isFatal: isFatalStreamError,
      onStatus: setStatus,
      onEvent: (e) => latest.current.onEvent(e),
      onPoll: () => latest.current.onRefresh(),
      onResync: () => latest.current.onRefresh(),
    });
    controller.start();
    return () => controller.stop();
  }, [ownerId]);

  return status;
}
