import { HttpErrorResponse } from '@angular/common/http';
import { ApiError, errorMessage, failureWords, GENERIC_COMMUNICATION_ERROR, NO_ANSWER } from './api-error';

const failure = (status: number) => new HttpErrorResponse({ status });

describe('errorMessage', () => {
  it('uses the message for that status', () => {
    expect(errorMessage(failure(404), { 404: 'Not there.', 400: 'Bad.' })).toBe('Not there.');
  });

  it('falls back to the generic message for other statuses', () => {
    expect(errorMessage(failure(500), { 404: 'Not there.' })).toBe(GENERIC_COMMUNICATION_ERROR);
  });

  it('falls back to the generic message without any table, and for things that are not HTTP errors', () => {
    expect(errorMessage(failure(400))).toBe(GENERIC_COMMUNICATION_ERROR);
    expect(errorMessage(new Error('boom'), { 400: 'Bad.' })).toBe(GENERIC_COMMUNICATION_ERROR);
  });
});

describe('ApiError', () => {
  const answered = (error: unknown) => new HttpErrorResponse({ status: 400, error });

  it("keeps what the server said in a JSON body's error, read from the text or already parsed", () => {
    expect(ApiError.from(answered('{"error":"Not that."}')).said).toBe('Not that.');
    expect(ApiError.from(answered({ error: 'Nor that.' })).said).toBe('Nor that.');
  });

  it('says nothing for a body without words in it', () => {
    for (const body of ['', 'oops', '{"error":""}', '{"error":3}', '[1]', null, 'null']) {
      expect(ApiError.from(answered(body)).said).toBeNull();
    }
    expect(ApiError.from(new Error('boom')).said).toBeNull();
    expect(new ApiError(0, 'x').said).toBeNull();
  });
});

describe('failureWords', () => {
  const failed = (status: number, body?: unknown) => new HttpErrorResponse({ status, error: body });

  it("gives the server's own words where it has any", () => {
    expect(failureWords(failed(400, { error: 'Frodo cannot be deleted' }), 'That could not be done.')).toBe(
      'Frodo cannot be deleted',
    );
  });

  it('says what kind of failure it was where the server gave no words', () => {
    expect(failureWords(failed(0), 'That could not be done.')).toBe(NO_ANSWER);
    expect(failureWords(failed(500), 'That could not be done.')).toBe('Server error (500): see the server log.');
    expect(failureWords(failed(503, 'down'), 'That could not be done.')).toBe(
      'Server error (503): see the server log.',
    );
    expect(failureWords(failed(404), 'That could not be done.')).toBe('That could not be done (HTTP 404).');
    expect(failureWords(failed(403), 'Refused')).toBe('Refused (HTTP 403).');
  });

  it('keeps the fallback for something that was never an answer', () => {
    expect(failureWords(new Error('down'), 'That could not be done.')).toBe('That could not be done.');
  });
});
