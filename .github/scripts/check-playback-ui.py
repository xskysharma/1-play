#!/usr/bin/env python3
"""Fail closed on player/recovery semantics in a fresh UIAutomator hierarchy."""
import sys
import xml.etree.ElementTree as ET

path, package, device, requirement = sys.argv[1:]
try:
    nodes = ET.parse(path).getroot().iter('node')
    labels = {node.get(key, '').strip() for node in nodes if node.get('package') == package
              for key in ('text', 'content-desc')}
except (OSError, ET.ParseError):
    sys.exit(1)
if requirement == 'labels':
    print('App UI labels:', sorted(labels))
    sys.exit(0)
if device == 'phone':
    player = bool({'Minimise', 'Seek video', 'Playback speed'} & labels)
    recovery = 'Retry' in labels
elif device == 'tv':
    player = any(label.startswith('Video. OK plays or pauses, left and right seek') for label in labels)
    recovery = 'Try again' in labels
else:
    sys.exit(2)
if (requirement == 'away' and not player and any(labels)) or (requirement == 'player' and player) or (requirement == 'recovery' and player and recovery):
    print(f'Observed {device} player {requirement} semantics')
    sys.exit(0)
sys.exit(1)
