import { describe, expect, it } from 'vitest';

import { shouldAutoStartMic, stripWakePhrase, transcriptStandbyHint } from './handsFree';

describe('shouldAutoStartMic', () => {
  const ready = {
    autoListen: true,
    tourOpen: false,
    onPhone: false,
    alreadyAttempted: false,
    micActive: false,
  };

  it('starts the mic when hands-free is enabled and nothing blocks it', () => {
    expect(shouldAutoStartMic(ready)).toBe(true);
  });

  it('stays off when hands-free is disabled', () => {
    expect(shouldAutoStartMic({ ...ready, autoListen: false })).toBe(false);
  });

  it('waits until the onboarding tour is closed', () => {
    expect(shouldAutoStartMic({ ...ready, tourOpen: true })).toBe(false);
  });

  it('does not auto-start on mobile phone view', () => {
    expect(shouldAutoStartMic({ ...ready, onPhone: true })).toBe(false);
  });

  it('does not re-start after the user already stopped it this session', () => {
    expect(shouldAutoStartMic({ ...ready, alreadyAttempted: true })).toBe(false);
  });

  it('skips when the microphone is already active', () => {
    expect(shouldAutoStartMic({ ...ready, micActive: true })).toBe(false);
  });
});

describe('transcriptStandbyHint', () => {
  it('explains Space and Hands-free when hands-free is off', () => {
    const hint = transcriptStandbyHint(false, false);
    expect(hint).toContain('Space');
    expect(hint).toContain('Hands-free');
  });

  it('tells the user they can speak anytime when hands-free is on without wake word', () => {
    const hint = transcriptStandbyHint(true, false);
    expect(hint).toContain('Hands-free is on');
    expect(hint).toContain('without pressing Space');
  });

  it('reminds the user to say JARVIS when wake word is also enabled', () => {
    const hint = transcriptStandbyHint(true, true);
    expect(hint).toContain('Hands-free is on');
    expect(hint).toContain('JARVIS');
  });
});


describe('stripWakePhrase', () => {
  it.each([
    ['Olá JARVIS', 'Pode falar.'],
    ['Oi, Jarvis, que horas são?', 'que horas são?'],
    ['Ei JARVIS abre a câmera', 'abre a câmera'],
    ['OK JARVIS, acenda a lanterna', 'acenda a lanterna'],
    ['Hey Jarvis, open settings', 'open settings'],
    ['Jarvis', 'Pode falar.'],
  ])('recognizes %s', (spoken, expected) => {
    expect(stripWakePhrase(spoken)).toBe(expected);
  });

  it('does not activate when JARVIS is mentioned in the middle', () => {
    expect(stripWakePhrase('quero falar com JARVIS agora')).toBeNull();
  });
});
