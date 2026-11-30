import { createContext, useContext } from 'react'
import type { User } from '../api/types'

export type Session =
  | { status: 'loading' }
  /**
   * `loggedOut`: the user chose to log out, so the next login starts fresh instead of returning to the old page.
   * `next`: where to go after logging out (default /login).
   */
  | { status: 'anonymous'; loggedOut?: boolean; next?: string }
  | { status: 'signed-in'; user: User }

export interface SessionApi {
  session: Session
  login: (email: string, password: string) => Promise<void>
  register: (email: string, password: string) => Promise<void>
  /** Starts a read-only session as the demo account; no password needed. */
  tryDemo: () => Promise<void>
  logout: (next?: string) => Promise<void>
}

export const SessionContext = createContext<SessionApi | null>(null)

export function useSession(): SessionApi {
  const value = useContext(SessionContext)
  if (!value) throw new Error('useSession must be used inside <SessionProvider>')
  return value
}
