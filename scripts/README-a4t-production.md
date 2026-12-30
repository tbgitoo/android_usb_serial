# A4-T production scripts (tablet deploy)

Deploy to Termux (isolated experiment dir; matches Android `TermuxRunCommandTransport.RECEIVER_SCRIPT_PATH`):

```sh
mkdir -p ~/experiments/serialusb-a4t
# copy serialusb-list and serialusb-receiver into that directory
chmod +x ~/experiments/serialusb-a4t/serialusb-list ~/experiments/serialusb-a4t/serialusb-receiver
```

Run (not globally installed):

```sh
~/experiments/serialusb-a4t/serialusb-list
```

Prerequisites unchanged: SerialUSBManager **RUN_COMMAND** permission + `allow-external-apps=true`.

Preserve POC: `~/a4t-runcommand-probe`, `~/a4t-runcommand-receiver.sh`.