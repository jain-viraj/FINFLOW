import { createContext, useCallback, useEffect, useState } from 'react';
import { applySession, authPost, errorMessage, onSessionChange, restoreSession } from '../services/api';

export const AuthContext = createContext(null);

export function AuthProvider({ children }) {
  const [account, setAccount] = useState(null);
  const [loading, setLoading] = useState(true);
  const [connectionError, setConnectionError] = useState('');

  const initialize = useCallback(async () => {
    setLoading(true);
    setConnectionError('');
    try {
      await restoreSession();
    } catch (error) {
      setConnectionError(errorMessage(error));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    onSessionChange(setAccount);
    initialize();
    return () => onSessionChange(() => {});
  }, [initialize]);

  async function signIn(path, data) {
    applySession(await authPost(path, data));
    setConnectionError('');
  }

  async function signOut() {
    await authPost('logout');
    applySession(null);
  }

  return <AuthContext.Provider value={{ account, updateAccount: setAccount, loading, connectionError, initialize, signIn, signOut }}>
    {children}
  </AuthContext.Provider>;
}
