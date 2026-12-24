import { ApiError } from '../api/client';
import { userMessage } from '../api/errorMessages';
import { IconAlert } from './Icons';

/** 문의할 때 서버 로그를 찾을 수 있도록 traceId를 함께 보여 준다 */
export function ErrorMessage({ error }: { error: unknown }) {
  if (!error) return null;
  const message = userMessage(error);
  return (
    <div className="error" role="alert">
      <IconAlert />
      <span className="error__body">
        {message}
        {error instanceof ApiError && error.traceId && (
          <small className="error__trace num">문의 코드 {error.traceId}</small>
        )}
      </span>
    </div>
  );
}
