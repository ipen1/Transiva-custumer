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
    ("merchant_require($conn, false, true, $requested)", endpoint),
    ("mm_active($membership)", endpoint),
    ("pos_access_open(", endpoint),
    ("Authorization", (java / 'MerchantHttpClient.java').read_text()),
    ("X-Device-UUID", (java / 'MerchantHttpClient.java').read_text()),
    ('MERCHANT_POS_LEASE_PUBLIC_KEY', (merchant / '.github/workflows/build-aab.yml').read_text()),
]:
    if key not in source:
        raise SystemExit(f'Release source missing POS contract entry: {key}')
if "pos_require_integrity(" in endpoint or "MerchantPosIntegrity.attach(" in (java / 'MerchantHttpClient.java').read_text():
    raise SystemExit('POS must use server authorization without a Play Integrity requirement.')
print(f'Merchant and Server POS protocol {provided[1]} verified from selected source revisions.')
