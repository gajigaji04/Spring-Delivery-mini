// @vitest-environment jsdom
import { screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { apiError, renderApp } from '../test/renderApp';
import PasswordResetPage from './PasswordResetPage';

const demoAccounts = { 'GET /api/users/demo-accounts': () => ({ body: [] }) };

describe('비밀번호 찾기 헤더', () => {
  it('로그인 상태면 내 정보로 가는 링크를 보여 준다', async () => {
    renderApp(<PasswordResetPage />, { role: 'CUSTOMER', routes: demoAccounts });

    // 로그인을 복구하기 전에도 로그인 링크를 잠깐 보여 주지 않는다
    expect(screen.queryByRole('link', { name: '로그인' })).toBeNull();
    expect((await screen.findByRole('link', { name: '내 정보로' })).getAttribute('href')).toBe('/me');
    expect(screen.queryByRole('link', { name: '로그인' })).toBeNull();
  });

  it('로그인하지 않았으면 로그인 링크를 보여 준다', async () => {
    renderApp(<PasswordResetPage />, {
      role: 'CUSTOMER',
      routes: { ...demoAccounts, 'POST /api/users/refresh': () => apiError(401, null) },
    });

    expect((await screen.findByRole('link', { name: '로그인' })).getAttribute('href')).toBe('/login');
    expect(screen.queryByRole('link', { name: '내 정보로' })).toBeNull();
  });
});
