"""Marketplaces de plugins : épinglage par SHA complet et plugins rattachés à un marketplace déclaré."""

from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'release'))

from plugin_marketplace_contracts import marketplace_errors  # noqa: E402

SHA = '0123456789abcdef0123456789abcdef01234567'


def settings(ref=SHA, plugin='outil@registre'):
    source = {'source': 'github', 'repo': 'exemple/registre'}
    if ref is not None:
        source['ref'] = ref
    return {'extraKnownMarketplaces': {'registre': {'source': source}}, 'enabledPlugins': {plugin: True}}


class PluginMarketplaceTest(unittest.TestCase):
    def test_full_sha_and_declared_marketplace_pass(self):
        self.assertEqual([], marketplace_errors(settings()))

    def test_missing_ref_names_the_marketplace(self):
        self.assertEqual(['marketplace registre has no ref, pin the full SHA of a reviewed commit'],
                         marketplace_errors(settings(ref=None)))

    def test_moving_or_abbreviated_ref_is_refused(self):
        for ref in ('main', 'v1.2.3', SHA[:39], SHA + '0', SHA[:12], SHA.upper(), ''):
            with self.subTest(ref=ref):
                self.assertEqual([f'marketplace registre has ref {ref!r}, not the full lowercase SHA of a commit'],
                                 marketplace_errors(settings(ref=ref)))

    def test_plugin_without_declared_marketplace_is_named(self):
        for plugin in ('outil@absent', 'outil', '@registre'):
            with self.subTest(plugin=plugin):
                self.assertEqual([f'plugin {plugin} names no marketplace declared in extraKnownMarketplaces'],
                                 marketplace_errors(settings(plugin=plugin)))


if __name__ == '__main__':
    unittest.main()
