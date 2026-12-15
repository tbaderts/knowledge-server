import { useReducer, useRef } from 'react';
import { kbApi } from '../services/api';
import { INITIAL_CHAT, chatSession, historyFor } from '../okf/chat';

/**
 * The chat conversation and its actions. It lives in App, so the conversation survives closing the
 * panel and opening documents; Stop and Clear abort the request still running.
 */
export function useChat() {
  const [state, dispatch] = useReducer(chatSession, INITIAL_CHAT);
  const abort = useRef<AbortController | null>(null);

  const ask = (question: string) => {
    const text = question.trim();
    if (!text || state.running) return;
    const messages = historyFor(state.turns, text);
    // the number the reducer gives this question
    const request = state.request + 1;
    dispatch({ type: 'asked', question: text });
    const controller = new AbortController();
    abort.current = controller;
    kbApi
      .chat(messages, controller.signal, (event) => dispatch({ type: 'event', request, event }))
      // a stream that ends without its final event; ignored when done or error already arrived
      .then(() => dispatch({ type: 'failed', request, message: 'The answer ended unexpectedly.' }))
      .catch((err: unknown) => {
        if (controller.signal.aborted) return;
        dispatch({ type: 'failed', request, message: err instanceof Error ? err.message : String(err) });
      });
  };

  const stop = () => {
    abort.current?.abort();
    dispatch({ type: 'stopped' });
  };

  const clear = () => {
    abort.current?.abort();
    dispatch({ type: 'cleared' });
  };

  return { ...state, ask, stop, clear };
}

export type Chat = ReturnType<typeof useChat>;
