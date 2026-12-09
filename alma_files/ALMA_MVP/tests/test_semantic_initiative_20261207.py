import json
import unittest
from types import SimpleNamespace
from backend.intent_router import interpret, memory_context
from backend.initiative_review import review

class FakeResponses:
    def __init__(self, answer):
        self.answer = answer
        self.request = None
    def create(self, **kwargs):
        self.request = kwargs
        return SimpleNamespace(output_text=json.dumps(self.answer))

def client(answer):
    return SimpleNamespace(responses=FakeResponses(answer))

class SemanticTests(unittest.TestCase):
    def test_old_client_and_memory(self):
        c = client({'steps':[{'kind':'clima','request':'clima','locations':['Rosario, Santa Fe, Argentina']}]})
        m = [{'kind':'explicit_memory','status':'active','content':'Vivo en Rosario, Santa Fe, Argentina'}]
        p = interpret(c,'test','Cómo está el clima?',[],m)
        self.assertEqual(len(p['steps'][0]['locations']),1)
        req = c.responses.request
        self.assertIn('Rosario', json.loads(req['input'])['memoria_activa'][0]['content'])
        self.assertFalse(req['store'])
        self.assertNotIn('pending', req['text']['format']['schema']['properties'])
    def test_private_and_inactive(self):
        self.assertEqual(memory_context([{'kind':'do_not_store','content':'x'},{'status':'superseded','content':'y'}]),[])
    def test_answer_evidence(self):
        plan = {'steps':[{'kind':'conversacion','request':'respuesta','locations':[]}], 'pending':{'action':'answer','answer':'Todas por igual'}}
        c=client(plan)
        result=interpret(c,'test','context',[],[], 'Cuál?', 'Todas por igual, sin prioridad')
        self.assertEqual(result['pending']['action'],'answer')
        result=interpret(c,'test','context',[],[], 'Cuál?', 'Buenos días')
        self.assertEqual(result['pending']['action'],'keep')
    def test_silence(self):
        c=client({'action':'silence','question':'','evidence':''})
        self.assertEqual(review(c,'test',None,'',[],[])['action'],'silence')
    def test_new_question(self):
        e = "Trabajo en diferentes horarios"
        q = "Que horario te sirve?"
        h = [{"role": "user", "content": e}]
        c = client({"action": "ask", "question": q,
                    "evidence": e, "reason": "Adaptar recordatorios"})
        r = review(c, "test", None, "", h, [])
        self.assertEqual(r["action"], "ask")
        self.assertEqual(r["evidence"], e)
        self.assertEqual(r["reason"], "Adaptar recordatorios")
        self.assertEqual(review(c, "test", None, "", [], [])["action"], "silence")
        self.assertEqual(review(c, "test", "Otra pregunta?", "", h, [])["action"], "silence")

    def test_unfounded_initiative(self):
        q = "Que informacion necesitas?"
        c = client({"action": "ask", "question": q,
                    "evidence": "", "reason": "Consultar"})
        for pending in (None, q):
            self.assertEqual(review(c, "test", pending, "", [], [])["action"], "silence")

    def test_closure_requires_user_evidence(self):
        c=client({'action':'resolved','question':'','evidence':'Ya está resuelto'})
        self.assertEqual(review(c,'test','¿Cuál?','',[{'role':'assistant','content':'Ya está resuelto'}],[])['action'],'silence')
        self.assertEqual(review(c,'test','¿Cuál?','',[{'role':'user','content':'Ya está resuelto'}],[])['action'],'resolved')
        self.assertEqual(review(c,'test',None,'',[{'role':'user','content':'Ya está resuelto'}],[])['action'],'silence')
    def test_invalid_output(self):
        c=client({'action':'ask','question':'x'*501,'evidence':''})
        self.assertEqual(review(c,'test',None,'',[],[])['action'],'silence')

if __name__ == '__main__': unittest.main()
