import { describe, expect, it } from 'vitest';
import { codeError, nameError, nextSortOrder, sortOrderError } from './commonCodes';

describe('공통코드 입력 검사', () => {
  it('코드는 대문자로 시작하는 대문자·숫자·밑줄 50자까지', () => {
    for (const ok of ['A', 'SOLD_OUT', 'A1', 'A'.repeat(50)]) expect(codeError(ok)).toBeNull();
    for (const bad of ['', 'sold_out', '1A', '_A', 'SOLD-OUT', 'SOLD OUT', '품절', 'A'.repeat(51)]) {
      expect(codeError(bad)).not.toBeNull();
    }
  });

  it('이름은 공백만이면 안 되고, 앞뒤 공백은 길이에서 뺀다', () => {
    expect(nameError('  ')).not.toBeNull();
    expect(nameError(` ${'가'.repeat(100)} `)).toBeNull();
    expect(nameError('가'.repeat(101))).not.toBeNull();
  });

  it('빈 정렬 순서를 0으로 보지 않는다', () => {
    for (const bad of ['', ' ', '-1', '1.5', '10000', '1e3']) expect(sortOrderError(bad)).not.toBeNull();
    for (const ok of ['0', '10', '9999']) expect(sortOrderError(ok)).toBeNull();
  });

  it('새 코드의 정렬 순서는 맨 뒤 10 간격, 한도를 넘지 않는다', () => {
    expect(nextSortOrder([])).toBe(10);
    expect(nextSortOrder([{ sortOrder: 90 }, { sortOrder: 15 }])).toBe(100);
    expect(nextSortOrder([{ sortOrder: 9999 }])).toBe(9999);
  });
});
