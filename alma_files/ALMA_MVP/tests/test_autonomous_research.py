import unittest
from types import SimpleNamespace as N
from backend.autonomous_research import investigate

def client(search=True, citation=True, status="completed"):
    calls = []
    output = []

    if search:
        output.append(N(type="web_search_call", status="completed"))

    annotations = []
    if citation:
        annotations.append(N(
            type="url_citation",
            url="https://example.org/research",
            title="Fuente de prueba"
        ))

    output.append(N(type="message", content=[
        N(annotations=annotations)
    ]))

    def create(**kwargs):
        calls.append(kwargs)
        return N(status=status, output=output,
                 output_text="Informe de prueba")

    return N(responses=N(create=create)), calls

class ResearchTests(unittest.TestCase):

    def test_disabled(self):
        c, calls = client()
        self.assertEqual(investigate(c, "test", "Tecnologia")["status"], "disabled")
        self.assertEqual(len(calls), 0)

    def test_research(self):
        c, calls = client()
        r = investigate(c, "test", "Tecnologia", enabled=True)
        self.assertEqual(r["status"], "researched")
        self.assertTrue(r["requires_validation"])
        self.assertEqual(len(r["sources"]), 1)
        self.assertEqual(calls[0]["max_tool_calls"], 2)
        self.assertFalse(calls[0]["store"])

    def test_no_search(self):
        c, _ = client(search=False)
        self.assertEqual(investigate(c, "test", "Tecnologia", enabled=True)["status"], "unverified")

    def test_no_sources(self):
        c, _ = client(citation=False)
        self.assertEqual(investigate(c, "test", "Tecnologia", enabled=True)["status"], "unverified")

    def test_incomplete(self):
        c, _ = client(status="incomplete")
        self.assertEqual(investigate(c, "test", "Tecnologia", enabled=True)["status"], "unverified")

    def test_invalid_topic(self):
        c, calls = client()
        with self.assertRaises(ValueError):
            investigate(c, "test", "", enabled=True)
        self.assertEqual(len(calls), 0)

if __name__ == "__main__":
    unittest.main()
