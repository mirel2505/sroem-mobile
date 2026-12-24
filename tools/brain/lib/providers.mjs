// Built-in provider presets. A config file can override any field or add new ones (any ACP command, any endpoint).
import { AcpProvider } from './acp.mjs';
import { ApiProvider } from './api.mjs';

export const PRESETS = {
  claude: { type: 'acp', command: 'npx', args: ['-y', '@zed-industries/claude-code-acp'] },
  codex: { type: 'acp', command: 'npx', args: ['-y', '@zed-industries/codex-acp'] },
  opencode: { type: 'acp', command: 'opencode', args: ['acp'] },
  gemini: { type: 'acp', command: 'npx', args: ['-y', '@google/gemini-cli', '--experimental-acp'] },
  anthropic: { type: 'anthropic', model: 'claude-sonnet-5-5', apiKeyEnv: 'ANTHROPIC_API_KEY' },
  openai: { type: 'openai', baseUrl: 'https://api.openai.com/v1', model: '', apiKeyEnv: 'OPENAI_API_KEY' },
  openrouter: { type: 'openai', baseUrl: 'https://openrouter.ai/api/v1', model: '', apiKeyEnv: 'OPENROUTER_API_KEY' },
  deepseek: { type: 'openai', baseUrl: 'https://api.deepseek.com/v1', model: 'deepseek-chat', apiKeyEnv: 'DEEPSEEK_API_KEY' },
  ollama: { type: 'openai', baseUrl: 'http://127.0.0.1:11434/v1', model: '', apiKey: 'ollama' },
};

export function makeProvider(name, config, { bot, log, system }) {
  const spec = { ...(PRESETS[name] || {}), ...(config.providers?.[name] || {}) };
  if (!spec.type) throw new Error(`Unknown provider "${name}". Known: ${Object.keys({ ...PRESETS, ...(config.providers || {}) }).join(', ')}.`);
  if (spec.type === 'acp') return new AcpProvider({ name, ...spec, bot, log });
  if (spec.type === 'openai' || spec.type === 'anthropic') return new ApiProvider({ name, ...spec, bot, log, system });
  throw new Error(`Provider "${name}": unknown type ${spec.type}.`);
}
