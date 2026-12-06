"""GTSWN client and TCP probes remain project-owned profiles."""
CONFIG = ('config/gtswn/gtswn.cfg', 'testworld', 'enableAgentTestHarness', 19871)
CLIENT_RUNNER = None
CLIENT_WORKSPACE = 'miaotest-client-qa'
CLIENT_METADATA = ('client-launch.json', 'host-helper-compile.json')
CLIENT_TOPOLOGY = 'dedicated-localhost-TCP'
CLIENT_JVMS = 2
CLIENT_SOURCES = ('tools/testlab/client_qa/GtswnQuantumClient.java', 'tools/testlab/client_qa/GtswnNativePartsClient.java')
CLIENT_JVM = ('-Dmiaotest.host.controller=miaotest.host.GtswnQuantumClient',)

def extra_changes(root, client, physical):
    from pathlib import Path
    network = Path(root) / 'config/gtswn/gtswn_network.cfg'
    if not client or not network.is_file():
        return []
    return [{'path': str(network), 'kind': 'preserve-network-config',
             'reason': 'Forge rewrites HUD option order on login; restore the registered client bytes after exit'}]


def prepared_bytes(entry, original):
    if entry['kind'] != 'preserve-network-config' or original is None:
        raise ValueError('Unknown GTSWN client configuration fixture')
    return original


def client_mode(args, config, preparing, blockers):
    mode = args.case if args.case in ('quantum.safety_client', 'quantum.native_parts_client', 'eu.link_dynamo_client', 'storage.wireless_client') else 'device.paged_client'
    if args.case not in ('all', mode):
        blockers.append('Native client adapter profile is ' + mode + '; other cases use their declared lane')
    return mode


def client_details(mode):
    if mode in ('quantum.native_parts_client', 'eu.link_dynamo_client', 'storage.wireless_client'):
        return {'tcpController': 'miaotest.host.GtswnNativePartsClient',
                'businessActor': {'level2': False, 'level4': False, 'evidence': 'native server permission checks required'},
                'input': 'program-driven vanilla hotbar, sneak and use bindings'}
    if mode != 'quantum.safety_client':
        return {}
    return {'businessActor': {'level2': False, 'level4': False, 'evidence': 'native server permission checks required'},
            'controller': 'server console only; real production C2S disc29/5/7 evidence required'}


def server_preparation(args, preparing, blockers):
    import host
    import preparation
    item = host.registered(args.registry, 'gtswn')
    try:
        host.require_java26(item['server_java'])
    except RuntimeError as error:
        blockers.append(str(error))
    host.server_world(item)
    entries = preparation.changes(item['_path'], 'gtswn') if preparing else []
    host.inventory(item['_path'] / 'mods')
    if not host.configuration(item['_path'], 'gtswn')['enabled'] and not preparing:
        blockers.append('GTSWN dedicated side testlab config disabled; --prepare covers both sides')
    if (item['_path'] / '.testlab-host/lease.json').exists() or host.recovery_pending(item):
        blockers.append('GTSWN dedicated side leased or recovery pending')
    return entries
