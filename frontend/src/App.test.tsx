import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';

import App from './App';

describe('App', () => {
  it('renders the neutral architecture foundation shell', () => {
    render(<App />);

    expect(
      screen.getByRole('heading', { name: 'BSGAiRankCompetition' }),
    ).toBeInTheDocument();
    expect(screen.getByText('Architecture foundation')).toBeInTheDocument();
  });
});
