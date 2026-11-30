import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import Login from './Login.jsx';

describe('Login', () => {
  beforeEach(() => {
    global.fetch = vi.fn(() => Promise.resolve({
      ok: true, status: 200,
      json: () => Promise.resolve({ authenticated: true, username: 'owner', role: 'OWNER', loginRequired: true }),
    }));
  });
  afterEach(() => vi.restoreAllMocks());

  function fill() {
    fireEvent.change(screen.getByLabelText(/username/i), { target: { value: 'owner' } });
    fireEvent.change(screen.getByLabelText(/password/i), { target: { value: 'pw' } });
  }

  it('POSTs urlencoded credentials to /api/auth/login and reports the identity', async () => {
    const onLogin = vi.fn();
    render(<Login onLogin={onLogin} />);
    fill();
    fireEvent.click(screen.getByRole('button', { name: /sign in/i }));

    await waitFor(() => expect(onLogin).toHaveBeenCalled());
    expect(onLogin.mock.calls[0][0]).toMatchObject({ username: 'owner', role: 'OWNER' });
    const call = global.fetch.mock.calls.find(([u]) => String(u).includes('/api/auth/login'));
    expect(call[1].method).toBe('POST');
    expect(call[1].body.toString()).toBe('username=owner&password=pw');
    expect(call[1].credentials).toBe('include');
  });

  it('shows the friendly message on a 401', async () => {
    global.fetch = vi.fn(() => Promise.resolve({
      ok: false, status: 401, statusText: 'Unauthorized',
      json: () => Promise.resolve({ detail: 'invalid username or password' }),
    }));
    render(<Login onLogin={vi.fn()} />);
    fill();
    fireEvent.click(screen.getByRole('button', { name: /sign in/i }));

    await waitFor(() => expect(screen.getByRole('alert').textContent).toMatch(/invalid username or password/i));
  });

  it('hides "Try the demo" unless the server offers it', () => {
    render(<Login onLogin={vi.fn()} />);
    expect(screen.queryByRole('button', { name: /try the demo/i })).toBeNull();
  });

  it('"Try the demo" POSTs to /api/auth/demo with no credentials and reports the identity', async () => {
    global.fetch = vi.fn(() => Promise.resolve({
      ok: true, status: 200,
      json: () => Promise.resolve({ authenticated: true, username: 'demo', role: 'DEMO', loginRequired: true }),
    }));
    const onLogin = vi.fn();
    render(<Login onLogin={onLogin} demoLogin />);
    fireEvent.click(screen.getByRole('button', { name: /try the demo/i }));

    await waitFor(() => expect(onLogin).toHaveBeenCalled());
    expect(onLogin.mock.calls[0][0]).toMatchObject({ username: 'demo', role: 'DEMO' });
    const call = global.fetch.mock.calls.find(([u]) => String(u).includes('/api/auth/demo'));
    expect(call[1].method).toBe('POST');
    expect(call[1].body).toBeUndefined();
  });

  it('disables submit until both fields are filled', () => {
    render(<Login onLogin={vi.fn()} />);
    expect(screen.getByRole('button', { name: /sign in/i }).disabled).toBe(true);
    fill();
    expect(screen.getByRole('button', { name: /sign in/i }).disabled).toBe(false);
  });
});
