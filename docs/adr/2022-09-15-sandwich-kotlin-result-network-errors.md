# Typed Network Error Pipeline with Sandwich and kotlin-result

- **Date**: 2022-09-15
- **Status**: Accepted

## Context

MangaDex and tracker API calls fail for many reasons, such as HTTP errors, rate limits, expired tokens, and network timeouts. Throwing raw exceptions across repositories and ViewModels hides error types and causes inconsistent UI error handling.

## Decision

Use `com.github.skydoves:sandwich` (`ApiResponse<T>`, added in `e404972138`) at Retrofit service boundaries. Map responses into `com.github.michaelbull.result.Result<V, ResultError>` (`kotlin-result`, added in `4aced11c75`) for domain and repository callers. Never swallow `CancellationException` in network or error mappers.

## Alternatives Rejected

- **Raw Retrofit `Response<T>` or thrown `HttpException`**: Requires `try/catch` blocks at every call site and leaks HTTP details into ViewModels.
- **Kotlin stdlib `kotlin.Result<T>`**: Only allows `Throwable` as the error type, so callers cannot exhaustively match typed `ResultError` values.

## Consequences

- **Positive**: Callers handle typed errors cleanly from Retrofit to UI state without exception-based control flow.
- **Trade-offs**: Every network wrapper must map `ApiResponse` to `Result` and rethrow `CancellationException` when catching broad exceptions.
