from pathlib import Path
root=Path(__file__).resolve().parents[2]
j=root/'app/src/main/java/com/transiva/app'
t=(j/'CustomerTripActivityScreenCore.java').read_text()
assert 'CustomerOrderState.targetsDelivery(lastStatus)&&drawAgreedServerRoute()' in t
assert 'navigation_revoked' in t and 'routeGeneration.incrementAndGet()' in t
assert 'tripStatusRead(this, CHECK_STATUS_URL' in t
assert 'executeHealth' in (j/'CustomerServerConnectionMonitor.java').read_text()
assert 'E2eeSync.queue' in (j/'E2eeEntry.java').read_text()
assert 'E2eeWorker.refresh' in (j/'E2eeEntry.java').read_text()
print('PASS V9.2 delivery snapshot / isolated health / encrypted outbox source contracts')
