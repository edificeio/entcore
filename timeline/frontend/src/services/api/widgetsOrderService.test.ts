import { pickOrder } from './widgetsOrderService';

const orderA = [{ name: 'agenda-widget', fullWidth: true }];
const orderB = [{ name: 'rss-widget' }];
const fallback = [{ name: 'cantine-widget' }];

describe('pickOrder with hostOnly', () => {
  it('uses the order of the hostname', () => {
    const content = { 'default': orderB, 'a.example.fr': orderA };
    expect(pickOrder(content, 'a.example.fr', { hostOnly: true })).toEqual(
      orderA,
    );
  });

  it('ignores the default order and a bare array', () => {
    expect(
      pickOrder({ default: orderB }, 'a.example.fr', { hostOnly: true }),
    ).toBeNull();
    expect(pickOrder(orderB, 'a.example.fr', { hostOnly: true })).toBeNull();
  });

  it('does not fall back to the default order when the hostname one is invalid', () => {
    const content = { 'default': orderB, 'a.example.fr': 'nope' };
    expect(pickOrder(content, 'a.example.fr', { hostOnly: true })).toBeNull();
  });
});

describe('pickOrder', () => {
  it('uses the order of the hostname', () => {
    const content = { 'default': fallback, 'a.example.fr': orderA };

    expect(pickOrder(content, 'a.example.fr')).toEqual(orderA);
  });

  it('uses the default order for a hostname the file does not list', () => {
    const content = { 'default': fallback, 'a.example.fr': orderA };

    expect(pickOrder(content, 'b.example.fr')).toEqual(fallback);
  });

  it('ignores the case of the keys', () => {
    const content = { 'default': fallback, 'A.Example.fr': orderA };

    expect(pickOrder(content, 'a.example.fr')).toEqual(orderA);
  });

  it('keeps an empty order, which hides every widget of the project', () => {
    const content = { 'default': fallback, 'a.example.fr': [] };

    expect(pickOrder(content, 'a.example.fr')).toEqual([]);
  });

  it('does not match a key with a port', () => {
    const content = { 'default': fallback, 'a.example.fr:443': orderA };

    expect(pickOrder(content, 'a.example.fr')).toEqual(fallback);
  });

  it('reads a bare array as the order of every hostname', () => {
    expect(pickOrder(orderB, 'a.example.fr')).toEqual(orderB);
  });

  it('skips an invalid order of the hostname and uses the default one', () => {
    const content = {
      'default': fallback,
      'a.example.fr': [{ name: 'agenda-widget', defaultVisibleFor: 'Teacher' }],
      'b.example.fr': orderB,
    };

    expect(pickOrder(content, 'a.example.fr')).toEqual(fallback);
    expect(pickOrder(content, 'b.example.fr')).toEqual(orderB);
  });

  it('resolves nothing without a usable order', () => {
    expect(pickOrder({ 'a.example.fr': orderA }, 'b.example.fr')).toBeNull();
    expect(pickOrder({ default: 'nope' }, 'b.example.fr')).toBeNull();
    expect(pickOrder(null, 'a.example.fr')).toBeNull();
    expect(pickOrder('a', 'a.example.fr')).toBeNull();
  });

  it('ignores inherited keys such as toString', () => {
    expect(pickOrder({ default: fallback }, 'toString')).toEqual(fallback);
  });
});
