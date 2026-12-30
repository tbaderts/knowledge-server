import { QueryClient } from '@tanstack/react-query';
import { HttpError } from './httpError';

const MAX_RETRIES = 3;

/**
 * The app's query client. A 4xx answer is final: the same request gets the same answer. Anything else
 * (a 5xx, a network failure) may pass, for example while the server starts, and is retried.
 */
export function createQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        retry: (failures, error) =>
          !(error instanceof HttpError && error.status >= 400 && error.status < 500) && failures < MAX_RETRIES,
      },
    },
  });
}
