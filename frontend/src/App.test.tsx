import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';

import App from './App';

describe('App', () => {
  it('renders the frontend contract foundation shell', () => {
    render(<App />);

    expect(
      screen.getByRole('heading', { name: 'ClickHouse 集群' }),
    ).toBeInTheDocument();
    expect(screen.getByText('集群列表占位')).toBeInTheDocument();
  });
});
