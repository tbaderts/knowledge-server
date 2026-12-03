// Query definitions shared by several components.
import { kbApi } from './api';

/**
 * Names and relations of a document. The header and the relations panel both use it; they mount
 * at different moments, so the result is kept fresh for a while and the later one makes no second
 * request.
 */
export const relationsQuery = (path: string) => ({
  queryKey: ['relations', path] as const,
  queryFn: () => kbApi.getRelations(path),
  staleTime: 60_000,
});
