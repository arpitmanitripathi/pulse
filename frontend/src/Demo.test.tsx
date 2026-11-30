import { screen, waitFor, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { fakeApi, problem } from './test/fakeApi'
import { renderApp } from './test/renderApp'

const READ_ONLY = 'This is a read-only demo, so changes are turned off. Create a free account to add your own monitors.'
const demoSession = {
  'POST /api/auth/refresh': { body: { accessToken: 'demo-token' } },
  'GET /api/me': { body: { id: 'd1', email: 'demo@example.com', readOnly: true } },
}

describe('read-only demo', () => {
  it('the login page opens the demo without a password', async () => {
    const { calls } = fakeApi({
      'POST /api/auth/refresh': { status: 401 },
      'GET /api/public/demo': { body: { available: true } },
      'POST /api/auth/demo': { body: { accessToken: 'demo-token', tokenType: 'Bearer', expiresIn: 900 } },
      'GET /api/me': { body: { id: 'd1', email: 'demo@example.com', readOnly: true } },
      'GET /api/monitors': { body: [] },
    })
    const { user } = renderApp('/login')

    await user.click(await screen.findByRole('button', { name: 'Try the demo, no sign-up' }))

    expect(await screen.findByText(/read-only demo/)).toBeInTheDocument()
    expect(screen.getByText('Demo account')).toBeInTheDocument()
    expect(screen.queryByText('demo@example.com')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Exit demo' })).toBeInTheDocument()
    expect(calls.find((c) => c.path === '/api/me')!.headers.Authorization).toBe('Bearer demo-token')
  })

  it('no demo button when the server has no demo', async () => {
    const { calls } = fakeApi({
      'POST /api/auth/refresh': { status: 401 },
      'GET /api/public/demo': { body: { available: false } },
    })
    renderApp('/login')

    await screen.findByRole('heading', { name: 'Log in' })
    await waitFor(() => expect(calls.some((c) => c.path === '/api/public/demo')).toBe(true))
    expect(screen.queryByRole('button', { name: /Try the demo/ })).not.toBeInTheDocument()
  })

  it('"Create a free account" leaves the demo and opens the sign-up form', async () => {
    let inDemo = true
    fakeApi({
      'POST /api/auth/refresh': () => (inDemo ? demoSession['POST /api/auth/refresh'] : { status: 401 }),
      'GET /api/me': demoSession['GET /api/me'],
      'GET /api/monitors': { body: [] },
      'POST /api/auth/logout': () => {
        inDemo = false
        return { status: 204 }
      },
    })
    const { user } = renderApp('/monitors')

    await user.click(await screen.findByRole('button', { name: 'Create a free account' }))

    expect(await screen.findByRole('heading', { name: 'Create your account' })).toBeInTheDocument()
  })

  it('a change the server refuses shows why', async () => {
    fakeApi({
      ...demoSession,
      'GET /api/monitors': { body: [] },
      'GET /api/status-pages': { body: [{ id: 'p1', slug: 'acme', title: 'Acme', monitorIds: [], createdAt: '' }] },
      'DELETE /api/status-pages/p1': problem(403, READ_ONLY),
    })
    const { user } = renderApp('/status-pages')

    await user.click(await screen.findByRole('button', { name: 'Delete' }))
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Delete page' }))

    expect(await screen.findByRole('alert')).toHaveTextContent(READ_ONLY)
    expect(screen.getByText('Acme')).toBeInTheDocument()
  })
})
