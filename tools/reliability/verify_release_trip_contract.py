"""Validate the cross-repository files used by the coordinated release."""
import sys
from pathlib import Path

server, driver = map(Path, sys.argv[1:3])
app = driver / "app/src/main/java/com/transiva/app"
for filename in (
    "customer_fare_boost.php", "driver_floating_orders.php", "driver_order_timeline_receipt.php",
    "driver_propose_location.php", "smart_waiting.php", "trans_simpel.php",
    "migrations/upgrade_driver_order_timeline.sql", "migrations/upgrade_floating_orders.sql",
    "migrations/upgrade_ride_stop_pricing_20261129.sql", "migrations/upgrade_three_stops.sql",
    "migrations/upgrade_trans_simpel_presence.sql", "driver_trans_simpel_presence.php",
    "maintenance/check_coordinated_release.php", "migrations/upgrade_trans_simpel_push_receipts.sql",
):
    if not (server / filename).is_file():
        raise SystemExit(f"Missing verified server file: {filename}")
for filename, contract in {
    "SimpelPushReceiptWorker.java": '"ack_received"',
    "DriverOrderTelemetryWorker.java": "driver_order_timeline_receipt.php",
    "DriverBubbleOrders.java": "reconcile(",
    "TransSimpelRoutePanel.java": "driver_propose_location.php",
    "TransSimpelPresence.java": "DashboardOfferForeground.copySimpelRequest",
}.items():
    if contract not in (app / filename).read_text():
        raise SystemExit(f"Driver revision is missing the coordinated change: {filename}")
print("Customer, Driver and server release contract present.")
