from pathlib import Path
import re
import sys

server, merchant = (Path(value) for value in sys.argv[1:3])
java = merchant / 'app/src/main/java/com/transiva/app'
endpoint = (server / 'merchant_pos.php').read_text()
activity = (java / 'MerchantPosActivity.java').read_text()
provided = re.search(r"'pos_protocol'\s*=>\s*(\d+)", endpoint)
required = re.search(r'optInt\("pos_protocol"\)\s*<\s*(\d+)', activity)
if not provided or not required or int(provided[1]) < int(required[1]):
    raise SystemExit('POS protocol mismatch in the selected Server and Merchant commits.')
for key, source in [
    ("'offline_lease'=>", endpoint),
    ("pos_require_integrity($method,$raw)", endpoint),
    ('X-Pos-Integrity', (java / 'MerchantPosIntegrity.java').read_text()),
    ('MERCHANT_POS_LEASE_PUBLIC_KEY', (merchant / '.github/workflows/build-aab.yml').read_text()),
]:
    if key not in source:
        raise SystemExit(f'Release source missing POS contract entry: {key}')
print(f'Merchant and Server POS protocol {provided[1]} verified from selected source revisions.')
