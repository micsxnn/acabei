// Escuta no mesmo socket em IPv4 e IPv6 quando o hub aceita qualquer
// interface: o celular chega direto pelo IPv6 global, sem relay nem servidor.
export function listenServer(server, { port, bind = '0.0.0.0', onListening, onError } = {}) {
  const onBindError = (error) => {
    if (onError) onError(error);
    else throw error;
  };
  server.once('error', onBindError);
  const handleListening = () => {
    server.off('error', onBindError);
    if (onListening) onListening();
  };
  if (bind === '0.0.0.0') {
    // sem host o Node usa :: (dual-stack) se houver IPv6, senão 0.0.0.0
    server.listen({ port, ipv6Only: false }, handleListening);
  } else {
    server.listen(
      { port, host: bind, ...(bind === '::' ? { ipv6Only: false } : {}) },
      handleListening,
    );
  }
  return server;
}
