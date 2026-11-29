import unittest

from check_release_inventory import check_components


class ReleaseInventoryTest(unittest.TestCase):
    purl = "pkg:maven/mobi.parchment/parchment@2.3.0?type=aar"
    seed = {"components": [{"purl": purl}]}
    spdx = {"packages": [{"externalRefs": [{"referenceType": "purl", "referenceLocator": purl}]}]}

    def test_accepts_two_inventories_that_include_the_maven_component(self):
        check_components(self.seed, self.spdx, self.seed)

    def test_refuses_an_empty_component_inventory(self):
        with self.assertRaisesRegex(ValueError, "no Maven components"):
            check_components({"components": []}, self.spdx, self.seed)

    def test_refuses_an_spdx_with_only_the_source_repository(self):
        with self.assertRaisesRegex(ValueError, "SPDX"):
            check_components(self.seed, {"packages": [{"name": "parchment"}]}, self.seed)

    def test_refuses_a_cyclonedx_with_only_the_source_repository(self):
        with self.assertRaisesRegex(ValueError, "CycloneDX"):
            check_components(self.seed, self.spdx, {"components": []})
