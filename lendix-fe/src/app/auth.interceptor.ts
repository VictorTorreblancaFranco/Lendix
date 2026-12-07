import { HttpBackend, HttpClient, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, switchMap, throwError } from 'rxjs';

export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const authenticatedRequest = req.clone({ withCredentials: true });
  const mutating = ["POST", "PUT", "PATCH", "DELETE"].includes(req.method);
  const csrfRequest = req.url.includes("/auth/csrf");
  const loginRequest = req.url.includes("/auth/login");
  const request$ = mutating && !csrfRequest && !loginRequest
    ? inject(HttpClient).get<{ token: string }>("/api/v1/auth/csrf", { withCredentials: true }).pipe(
        switchMap(({ token }) => next(authenticatedRequest.clone({ setHeaders: { "X-XSRF-TOKEN": token } }))),
      )
    : next(authenticatedRequest);
  return request$.pipe(
    catchError((error) => {
      if (error.status === 401 && !req.url.includes('/auth/login')) {
        window.dispatchEvent(new CustomEvent('lendix:session-expired'));
      }
      return throwError(() => error);
    }),
  );
};
