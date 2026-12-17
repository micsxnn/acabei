import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import {
  addPortMapping,
  createRemoteAccess,
  ensurePortMapping,
  getExternalIpAddress,
  globalIpv6Addresses,
  isGlobalIpv6,
  isPublicIpv4,
  parseControlUrl,
} from '../src/upnp.js';

/* ---------- helpers: um roteador IGD fake, só em HTTP ---------- */

const DESCRIPTION_XML = `<?xml version="1.0"?>
<root xmlns="urn:schemas-upnp-org:device-1-0">
  <device>
    <deviceType>urn:schemas-upnp-org:device:InternetGatewayDevice:1</deviceType>
    <serviceList>
      <service>
        <serviceType>urn:schemas-upnp-org:service:WANCommonInterfaceConfig:1</serviceType>
        <controlURL>/upnp/control/WANCommonIFC1</controlURL>
      </service>
      <service>
        <serviceType>urn:schemas-upnp-org:service:WANIPConnection:1</serviceType>
        <controlURL>/upnp/control/WANIPConn1</controlURL>
      </service>
    </serviceList>
  </device>
</root>`;

function soapResponse(action, inner) {
  return [
    '<?xml version="1.0"?>',
    '<SOAP-ENV:Envelope xmlns:SOAP-ENV="http://schemas.xmlsoap.org/soap/envelope/">',
    '<SOAP-ENV:Body>',
    `<m:${action}Response xmlns:m="urn:schemas-upnp-org:service:WANIPConnection:1">`,
    inner,
    `</m:${action}Response>`,
    '</SOAP-ENV:Body>',
    '</SOAP-ENV:Envelope>',
  ].join('');
}

function soapFault(code, description) {
  return [
    '<?xml version="1.0"?>',
    '<SOAP-ENV:Envelope xmlns:SOAP-ENV="http://schemas.xmlsoap.org/soap/envelope/">',
    '<SOAP-ENV:Body><SOAP-ENV:Fault>',
    '<detail><UPnPError xmlns="urn:schemas-upnp-org:control-1-0">',
    `<errorCode>${code}</errorCode>`,
    `<errorDescription>${description}</errorDescription>`,
    '</UPnPError></detail>',
    '</SOAP-ENV:Fault></SOAP-ENV:Body>',
    '</SOAP-ENV:Envelope>',
  ].join('');
}

// fakeIGD: roteador que responde SOAP; options controlam o comportamento
function startFakeIgd({
  externalIp = '203.0.113.45',
  refusePorts = [],
} = {}) {
  const added = [];
  let lastAction = '';
  const server = http.createServer((req, res) => {
    let body = '';
    req.on('data', (chunk) => { body += chunk; });
    req.on('end', () => {
      if (req.url === '/desc.xml') {
        res.writeHead(200, { 'content-type': 'text/xml' });
        res.end(DESCRIPTION_XML);
        return;
      }
      lastAction = (req.headers.soapaction || '').replace(/"/g, '').split('#')[1] || '';
      if (lastAction === 'GetExternalIPAddress') {
        res.writeHead(200, { 'content-type': 'text/xml' });
        res.end(soapResponse('GetExternalIPAddress', `<NewExternalIPAddress>${externalIp}</NewExternalIPAddress>`));
        return;
      }
      if (lastAction === 'AddPortMapping') {
        const port = Number(body.match(/<NewExternalPort>(\d+)<\/NewExternalPort>/)?.[1]);
        if (refusePorts.includes(port)) {
          res.writeHead(500, { 'content-type': 'text/xml' });
          res.end(soapFault(718, 'ConflictInMappingEntry'));
          return;
        }
        added.push(port);
        res.writeHead(200, { 'content-type': 'text/xml' });
        res.end(soapResponse('AddPortMapping', ''));
        return;
      }
      res.writeHead(401);
      res.end();
    });
  });
  return new Promise((resolve) => {
    server.listen(0, '127.0.0.1', () => {
      const { port } = server.address();
      resolve({
        added,
        lastAction: () => lastAction,
        gateway: {
          serviceType: 'urn:schemas-upnp-org:service:WANIPConnection:1',
          controlUrl: `http://127.0.0.1:${port}/upnp/control/WANIPConn1`,
        },
        descriptionUrl: `http://127.0.0.1:${port}/desc.xml`,
        close: () => new Promise((done) => server.close(done)),
      });
    });
  });
}

function waitFor(condition, { timeoutMs = 3000, step = 20 } = {}) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('condição não aconteceu a tempo')), timeoutMs);
    const poll = () => {
      if (condition()) {
        clearTimeout(timer);
        resolve();
      } else {
        setTimeout(poll, step);
      }
    };
    poll();
  });
}

/* ---------- classificações de endereço ---------- */

test('isPublicIpv4 aceita público e recusa privado, CGNAT e lixo', () => {
  assert.equal(isPublicIpv4('8.8.8.8'), true);
  assert.equal(isPublicIpv4('203.0.113.45'), true);
  assert.equal(isPublicIpv4('172.32.1.1'), true);
  assert.equal(isPublicIpv4('100.128.0.1'), true);
  assert.equal(isPublicIpv4('10.1.2.3'), false);
  assert.equal(isPublicIpv4('192.168.0.10'), false);
  assert.equal(isPublicIpv4('172.16.0.1'), false);
  assert.equal(isPublicIpv4('172.31.255.255'), false);
  assert.equal(isPublicIpv4('100.64.0.1'), false);
  assert.equal(isPublicIpv4('100.127.255.255'), false);
  assert.equal(isPublicIpv4('169.254.9.9'), false);
  assert.equal(isPublicIpv4('127.0.0.1'), false);
  assert.equal(isPublicIpv4('banana'), false);
  assert.equal(isPublicIpv4('256.1.1.1'), false);
  assert.equal(isPublicIpv4(''), false);
  assert.equal(isPublicIpv4(null), false);
});

test('isGlobalIpv6 e globalIpv6Addresses filtram link-local e ULA', () => {
  assert.equal(isGlobalIpv6('2001:db8::42'), true);
  assert.equal(isGlobalIpv6('2804:1234::1'), true);
  assert.equal(isGlobalIpv6('fe80::1234:56ff:fe78:9abc'), false);
  assert.equal(isGlobalIpv6('fd12::1'), false);
  assert.equal(isGlobalIpv6('fc00::1'), false);
  assert.equal(isGlobalIpv6('192.168.0.1'), false);
  assert.equal(isGlobalIpv6(''), false);

  const addresses = globalIpv6Addresses({
    wlan0: [
      { family: 'IPv6', address: 'fe80::1%wlan0', internal: false, scopeid: 3 },
      { family: 'IPv6', address: '2804:7f7e:dead:beef::1', internal: false, scopeid: 0 },
    ],
    lo: [{ family: 'IPv6', address: '::1', internal: true }],
    docker0: [{ family: 'IPv6', address: 'fd42::1', internal: false, scopeid: 0 }],
  });
  assert.deepEqual(addresses, ['2804:7f7e:dead:beef::1']);
});

/* ---------- XML de descrição do roteador ---------- */

test('parseControlUrl acha o serviço WAN e resolve controlURL relativa', () => {
  const parsed = parseControlUrl(DESCRIPTION_XML, 'http://192.168.0.1:49152/desc.xml');
  assert.equal(parsed.serviceType, 'urn:schemas-upnp-org:service:WANIPConnection:1');
  assert.equal(parsed.controlUrl, 'http://192.168.0.1:49152/upnp/control/WANIPConn1');
});

test('parseControlUrl volta vazio quando não há serviço WAN', () => {
  const xml = '<service><serviceType>urn:schemas-upnp-org:service:LANHostConfigManagement:1</serviceType><controlURL>/x</controlURL></service>';
  assert.equal(parseControlUrl(xml, 'http://192.168.0.1/desc.xml'), null);
});

/* ---------- SOAP contra o IGD fake ---------- */

test('getExternalIpAddress extrai o IP do SOAP', async () => {
  const igd = await startFakeIgd();
  try {
    assert.equal(await getExternalIpAddress(igd.gateway), '203.0.113.45');
    assert.match(igd.lastAction(), /GetExternalIPAddress/);
  } finally {
    await igd.close();
  }
});

test('getExternalIpAddress recusa IP privado que o roteador reportar', async () => {
  const igd = await startFakeIgd({ externalIp: '10.99.99.99' });
  try {
    assert.equal(await getExternalIpAddress(igd.gateway), null);
  } finally {
    await igd.close();
  }
});

test('addPortMapping abre a porta e recusa a porta que o roteador nega', async () => {
  const igd = await startFakeIgd({ refusePorts: [4750] });
  try {
    await addPortMapping(igd.gateway, { externalPort: 4747, internalPort: 4747, internalClient: '192.168.0.42' });
    assert.deepEqual(igd.added, [4747]);
    await assert.rejects(
      addPortMapping(igd.gateway, { externalPort: 4750, internalPort: 4747, internalClient: '192.168.0.42' }),
      /recusou a porta 4750/,
    );
  } finally {
    await igd.close();
  }
});

test('ensurePortMapping tenta a porta vizinha quando a primeira está ocupada', async () => {
  const igd = await startFakeIgd({ refusePorts: [4747, 4748] });
  try {
    const opened = await ensurePortMapping(igd.gateway, { internalPort: 4747, internalClient: '192.168.0.42' });
    assert.equal(opened, 4749);
    assert.deepEqual(igd.added, [4749]);
  } finally {
    await igd.close();
  }
});

/* ---------- gerente do acesso remoto, ponta a ponta ---------- */

test('gerente ativo: descobre roteador, abre porta e publica o endereço', async () => {
  const igd = await startFakeIgd();
  const updates = [];
  const remote = createRemoteAccess({
    port: 4747,
    lanHostProvider: () => '192.168.0.42',
    ipv6Provider: () => ['2804:7f7e::42'],
    gatewayFinder: async () => {
      const xml = await fetch(igd.descriptionUrl).then((r) => r.text());
      return parseControlUrl(xml, igd.descriptionUrl);
    },
    refreshMs: 3_600_000,
  });
  const stopListening = remote.onUpdate((state) => updates.push(state));
  try {
    remote.start();
    await waitFor(() => remote.state().status === 'active');
    const state = remote.state();
    assert.equal(state.wanIp, '203.0.113.45');
    assert.equal(state.externalPort, 4747);
    assert.equal(state.publicUrl, 'http://203.0.113.45:4747');
    assert.equal(state.lanUrl, 'http://192.168.0.42:4747');
    assert.deepEqual(state.ipv6, ['2804:7f7e::42']);
    assert.equal(igd.added.includes(4747), true);
    assert.ok(updates.some((item) => item.status === 'active' && item.publicUrl === 'http://203.0.113.45:4747'));
  } finally {
    stopListening();
    remote.stop();
    await igd.close();
  }
});

test('gerente bloqueado: roteador atrás de CGNAT não ganha caminho', async () => {
  const igd = await startFakeIgd({ externalIp: '100.64.12.34' });
  const remote = createRemoteAccess({
    port: 4747,
    lanHostProvider: () => '192.168.0.42',
    gatewayFinder: async () => {
      const xml = await fetch(igd.descriptionUrl).then((r) => r.text());
      return parseControlUrl(xml, igd.descriptionUrl);
    },
    refreshMs: 3_600_000,
  });
  try {
    remote.start();
    await waitFor(() => remote.state().status === 'blocked');
    const state = remote.state();
    assert.equal(state.publicUrl, null);
    assert.match(state.reason, /IP público|CGNAT/i);
  } finally {
    remote.stop();
    await igd.close();
  }
});

test('gerente indisponível: sem roteador UPnP, o estado é honesto', async () => {
  const remote = createRemoteAccess({
    port: 4747,
    lanHostProvider: () => '192.168.0.42',
    gatewayFinder: async () => null,
    refreshMs: 3_600_000,
  });
  try {
    remote.start();
    await waitFor(() => remote.state().status === 'unavailable');
    assert.match(remote.state().reason, /roteador/);
  } finally {
    remote.stop();
  }
});

test('gerente desligado quando o hub está preso ao localhost', () => {
  const remote = createRemoteAccess({
    port: 4747,
    bind: '127.0.0.1',
    lanHostProvider: () => null,
    gatewayFinder: async () => { throw new Error('não devia procurar'); },
  });
  assert.equal(remote.state().status, 'disabled');
  remote.start(); // não deve nem tentar descobrir
  assert.equal(remote.state().status, 'disabled');
  remote.stop();
});

test('gerente indisponível mantém IPv6 global disponível sem UPnP', async () => {
  const updates = [];
  const remote = createRemoteAccess({
    port: 4747,
    lanHostProvider: () => '192.168.0.42',
    ipv6Provider: () => ['2804:7f7e::42', '2804:7f7e::43'],
    gatewayFinder: async () => null,
    refreshMs: 3_600_000,
  });
  const stopListening = remote.onUpdate((state) => updates.push(state));
  try {
    assert.deepEqual(remote.state().ipv6, ['2804:7f7e::42', '2804:7f7e::43']);
    remote.start();
    await waitFor(() => remote.state().status === 'unavailable');
    assert.deepEqual(remote.state().ipv6, ['2804:7f7e::42', '2804:7f7e::43']);
    assert.equal(remote.state().publicUrl, null);
    assert.ok(updates.some((item) => item.status === 'unavailable' && item.ipv6.includes('2804:7f7e::42')));
  } finally {
    stopListening();
    remote.stop();
  }
});

test('gerente bloqueado por CGNAT mantém IPv6 global disponível', async () => {
  const igd = await startFakeIgd({ externalIp: '100.64.12.34' });
  const remote = createRemoteAccess({
    port: 4747,
    lanHostProvider: () => '192.168.0.42',
    ipv6Provider: () => ['2804:7f7e::99'],
    gatewayFinder: async () => {
      const xml = await fetch(igd.descriptionUrl).then((r) => r.text());
      return parseControlUrl(xml, igd.descriptionUrl);
    },
    refreshMs: 3_600_000,
  });
  try {
    remote.start();
    await waitFor(() => remote.state().status === 'blocked');
    assert.deepEqual(remote.state().ipv6, ['2804:7f7e::99']);
  } finally {
    remote.stop();
    await igd.close();
  }
});
