import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import * as systemApi from '../api/adminSystem';
import { renderPage } from '../test/pageTestUtils';
import { AdminSystemPage } from './AdminSystemPage';

describe('AdminSystemPage', () => {
  it('types a custom engine name, discovers models and saves without engine-specific controls', async () => {
    const config: systemApi.HermesBackendConfigResponse = {
      systemMode: 'enabled',
      backends: [{
        id: 'local-0', label: 'Local', provider: 'custom-engine', baseUrl: 'http://192.168.0.60:8081/v1', model: 'swift-model',
        apiMode: 'chat-completions', timeoutSeconds: 30, contextWindow: 65536, healthy: true,
        toolCapable: true, detail: null, lastValidatedAt: null, validationStatus: 'OK',
        apiKeyConfigured: false, reasoningDisabled: false,
      }],
      routes: [], profiles: [], fallback: null, globalOverride: null,
    };
    vi.spyOn(systemApi, 'getHermesBackendConfig').mockResolvedValue(config);
    const discover = vi.spyOn(systemApi, 'getHermesFallbackModels').mockResolvedValue({ models: ['swift-model'], items: [] });
    const save = vi.spyOn(systemApi, 'updateHermesBackendConfig').mockImplementation(async (value) => value);
    renderPage(<AdminSystemPage />);
    const user = userEvent.setup();
    const engineInput = await screen.findByRole('textbox', { name: 'Engine' });
    expect(engineInput).toHaveValue('custom-engine');
    await user.clear(engineInput);
    await user.type(engineInput, 'my-engine');
    expect(screen.queryByRole('switch', { name: /Disable reasoning/ })).not.toBeInTheDocument();
    expect(screen.getByRole('textbox', { name: 'OpenAI-compatible base URL' })).toHaveValue('http://192.168.0.60:8081/v1');
    await user.click(screen.getByRole('button', { name: 'Load local models' }));
    await waitFor(() => expect(discover).toHaveBeenCalledWith('my-engine', 'http://192.168.0.60:8081/v1', undefined, 'local-0'));
    await user.click(screen.getByRole('button', { name: 'Save and apply' }));
    await waitFor(() => expect(save).toHaveBeenCalledWith(expect.objectContaining({
      backends: [expect.objectContaining({ provider: 'my-engine', model: 'swift-model', reasoningDisabled: false })],
    })));
  });

  it('starts new local backends blank and blocks discovery and saving until fields are complete', async () => {
    vi.spyOn(systemApi, 'getHermesBackendConfig').mockResolvedValue({
      systemMode: 'enabled',
      backends: [{
        id: 'local-0', label: 'Local', provider: '', baseUrl: '', model: '',
        apiMode: 'chat-completions', timeoutSeconds: 30, contextWindow: 65536, healthy: true,
        toolCapable: true, detail: null, lastValidatedAt: null, validationStatus: 'OK',
        apiKeyConfigured: false, reasoningDisabled: false,
      }],
      routes: [], profiles: [], fallback: null, globalOverride: null,
    });
    const discover = vi.spyOn(systemApi, 'getHermesFallbackModels').mockResolvedValue({ models: [], items: [] });
    renderPage(<AdminSystemPage />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Add local backend' }));

    const engineInputs = screen.getAllByRole('textbox', { name: 'Engine' });
    const baseUrlInputs = screen.getAllByRole('textbox', { name: 'OpenAI-compatible base URL' });
    expect(engineInputs.at(-1)).toHaveValue('');
    expect(baseUrlInputs.at(-1)).toHaveValue('');
    expect(screen.getByRole('button', { name: 'Load local models' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Save and apply' })).toBeDisabled();
    expect(discover).not.toHaveBeenCalled();
  });

  it('offers the context window steps and saves the selected value', async () => {
    vi.spyOn(systemApi, 'getHermesBackendConfig').mockResolvedValue({
      systemMode: 'enabled',
      backends: [{
        id: 'local-0', label: 'Local', provider: 'custom-engine', baseUrl: 'http://custom-engine:11434', model: 'qwen',
        apiMode: 'chat-completions', timeoutSeconds: 30, contextWindow: 65536, healthy: true,
        toolCapable: true, detail: null, lastValidatedAt: null, validationStatus: 'OK',
        apiKeyConfigured: false, reasoningDisabled: false,
      }],
      routes: [], profiles: [], fallback: null, globalOverride: null,
    });
    const save = vi.spyOn(systemApi, 'updateHermesBackendConfig').mockImplementation(async (value) => value);
    renderPage(<AdminSystemPage />);
    const user = userEvent.setup();

    const contextInput = await screen.findByRole('textbox', { name: 'Context window' });
    expect(contextInput).toHaveValue('64K');
    await user.click(contextInput);
    const labels = ['32K', '64K', '128K', '256K', '384K', '512K', '768K', '1M'];
    const contextList = screen.getByRole('listbox', { name: 'Context window', hidden: true });
    const options = within(contextList).getAllByRole('option', { hidden: true });
    expect(options.map((option) => option.textContent)).toEqual(labels);
    await user.keyboard('{ArrowDown}{ArrowDown}{ArrowDown}{Enter}');
    expect(contextInput).toHaveValue('384K');
    await user.click(screen.getByRole('button', { name: 'Save and apply' }));

    await waitFor(() => expect(save).toHaveBeenCalledWith(expect.objectContaining({
      backends: [expect.objectContaining({ contextWindow: 393216 })],
    })));
  });

  it('renders configured AI backends and routes', async () => {
    vi.spyOn(systemApi, 'getHermesBackendConfig').mockResolvedValue({
      systemMode: 'enabled',
      backends: [
        {
          id: 'openai', label: 'OpenAI', provider: 'openai', baseUrl: null, model: 'gpt-6.1-sol',
          apiMode: 'responses', timeoutSeconds: 30, contextWindow: 100000, healthy: true,
          toolCapable: true, detail: null, lastValidatedAt: null, validationStatus: 'OK',
          apiKeyConfigured: true, reasoningDisabled: false,
        },
        {
          id: 'local-0', label: 'Local', provider: 'custom-engine', baseUrl: 'http://custom-engine:11434', model: 'qwen',
          apiMode: 'chat-completions', timeoutSeconds: 30, contextWindow: 8192, healthy: true,
          toolCapable: true, detail: null, lastValidatedAt: null, validationStatus: 'OK',
          apiKeyConfigured: false, reasoningDisabled: false,
        },
      ],
      routes: [{
        id: 'chat', label: 'Chat', backendId: 'openai', provider: 'openai', baseUrl: null,
        model: 'gpt-6.1-sol', apiMode: 'responses', timeoutSeconds: 30, contextWindow: 100000,
        healthy: true, toolCapable: true, detail: null,
      }],
      profiles: [], fallback: null, globalOverride: null,
    });

    renderPage(<AdminSystemPage />);

    expect(await screen.findByText('Manage AI Routes')).toBeInTheDocument();
    expect(await screen.findByText('OpenAI backend')).toBeInTheDocument();
    expect(screen.getByText('Route selection')).toBeInTheDocument();

    const user = userEvent.setup();
    const modelInput = screen.getAllByRole('textbox', { name: 'Model' })[0];
    expect(modelInput).toHaveValue('gpt-6.1-sol');
    await user.click(modelInput);
    const models = await screen.findAllByText(/^gpt-6/);
    expect(models.map((model) => model.textContent)).toEqual([
      'gpt-6-luna', 'gpt-6-sol', 'gpt-6-astra', 'gpt-6.1-sol',
    ]);
    expect(screen.queryByText('gpt-5.5')).not.toBeInTheDocument();
  });

  it('marks backend field rows, info rows and save actions for mobile stacking', async () => {
    vi.spyOn(systemApi, 'getHermesBackendConfig').mockResolvedValue({
      systemMode: 'enabled',
      backends: [
        {
          id: 'openai', label: 'OpenAI', provider: 'openai', baseUrl: null, model: 'gpt-6.1-sol',
          apiMode: 'responses', timeoutSeconds: 30, contextWindow: 100000, healthy: true,
          toolCapable: true, detail: null, lastValidatedAt: null, validationStatus: 'OK',
          apiKeyConfigured: true, reasoningDisabled: false,
        },
        {
          id: 'local-0', label: 'Local', provider: 'custom-engine', baseUrl: 'http://custom-engine:11434', model: 'qwen',
          apiMode: 'chat-completions', timeoutSeconds: 30, contextWindow: 8192, healthy: true,
          toolCapable: true, detail: null, lastValidatedAt: null, validationStatus: 'OK',
          apiKeyConfigured: false, reasoningDisabled: false,
        },
      ],
      routes: [{
        id: 'chat', label: 'Chat', backendId: 'openai', provider: 'openai', baseUrl: null,
        model: 'gpt-6.1-sol', apiMode: 'responses', timeoutSeconds: 30, contextWindow: 100000,
        healthy: true, toolCapable: true, detail: null,
      }],
      profiles: [], fallback: null, globalOverride: null,
    });

    const { container } = renderPage(<AdminSystemPage />);
    await screen.findByText('OpenAI backend');

    const fieldRows = container.querySelectorAll('.system-field-row');
    expect(fieldRows.length).toBeGreaterThanOrEqual(5);
    expect(container.querySelector('.system-info-row')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Save and apply' }).closest('.system-actions')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Add local backend' }).closest('.system-actions')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Load local models' }).closest('.system-fixed')).toBeInTheDocument();
    expect(screen.getByText('Model list source').closest('.system-field-row')).toBeInTheDocument();
    const routeRow = screen.getByText('Chat').closest('.system-field-row');
    expect(routeRow).toBeInTheDocument();
  });

  it('shows an unsupported saved OpenAI model as invalid', async () => {
    vi.spyOn(systemApi, 'getHermesBackendConfig').mockResolvedValue({
      systemMode: 'enabled',
      backends: [{
        id: 'openai', label: 'OpenAI', provider: 'openai', baseUrl: null, model: 'gpt-5.5',
        apiMode: 'responses', timeoutSeconds: 30, contextWindow: null, healthy: true,
        toolCapable: true, detail: null, lastValidatedAt: null, validationStatus: 'OK',
        apiKeyConfigured: true, reasoningDisabled: false,
      }, {
        id: 'local-0', label: 'Local', provider: 'custom-engine', baseUrl: 'http://custom-engine:11434', model: 'qwen',
        apiMode: 'chat-completions', timeoutSeconds: 30, contextWindow: 8192, healthy: true,
        toolCapable: true, detail: null, lastValidatedAt: null, validationStatus: 'OK',
        apiKeyConfigured: false, reasoningDisabled: false,
      }],
      routes: [], profiles: [], fallback: null, globalOverride: null,
    });

    renderPage(<AdminSystemPage />);

    expect(await screen.findByText('Saved OpenAI model "gpt-5.5" is not supported. Choose one of the available GPT-6 models.')).toBeInTheDocument();
    expect(screen.getByText('The saved OpenAI model is no longer supported. Select gpt-6-luna, gpt-6-sol, gpt-6-astra, or gpt-6.1-sol before saving route changes.')).toBeInTheDocument();
  });
});
