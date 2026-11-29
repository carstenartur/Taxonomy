"""Only change the structured engine configuration on the frozen original vLLM launch."""
import hashlib,os,re,sys,time,json
from pathlib import Path
mode=sys.argv[1]
profile={"backend":"xgrammar","disable_any_whitespace":True}
qa=Path(os.environ['QA_EVIDENCE'])
src=Path('.github/land-qa/model.sh')
line='--enforce-eager '+chr(92)
new=line[:-1]+"--structured-outputs-config '"+json.dumps(profile,separators=(',',':'))+"' "+chr(92)
if mode=='prepare':
    shell=src.read_text(); assert shell.count(line)==1
    out=Path(os.environ['QA_RUNTIME'])/'compact-model.sh'
    out.write_text(shell.replace(line,new))
    print('Only launch-time profile changed:',profile)
else:
    roots=[p for p in Path(os.environ['RUNNER_TEMP']).glob('land-model.*') if (p/'native-server.log').is_file()]
    assert len(roots)==1,roots
    native=roots[0]
    log=(native/'native-server.log').read_text()
    clean=re.sub(r'\x1b\[[0-9;]*[a-zA-Z]','',log)
    matched=[s for s in clean.splitlines() if 'Initializing a V1 LLM engine' in s and 'structured_outputs_config=' in s]
    assert len(matched)==1, 'Expected actual EngineCore startup configuration'
    config=re.search(r'structured_outputs_config=(StructuredOutputsConfig\([^)]*\))',matched[0])
    assert config and "backend='xgrammar'" in config[1] and 'disable_any_whitespace=True' in config[1], matched[0]
    argv=None
    for item in Path('/proc').glob('[0-9]*/cmdline'):
        try: args=[v.decode(errors='replace') for v in item.read_bytes().split(b'\0') if v]
        except OSError: continue
        if 'serve' in args and '--structured-outputs-config' in args and '--served-model-name' in args:
            arg=args[args.index('--structured-outputs-config')+1]
            if json.loads(arg)==profile: argv=args;break
    assert argv
    native_conf=list((native/'venv/lib').glob('python*/site-packages/vllm/config/structured_outputs.py'))
    native_xg=list((native/'venv/lib').glob('python*/site-packages/vllm/v1/structured_output/backend_xgrammar.py'))
    assert len(native_conf)==len(native_xg)==1
    assert 'any_whitespace=not self.disable_any_whitespace' in native_xg[0].read_text()
    evidence={'startedConfig':config[1],'nativeArgvProfile':profile,'pinnedConfigSourceSha256':hashlib.sha256(native_conf[0].read_bytes()).hexdigest(),'xgrammarBackendSourceSha256':hashlib.sha256(native_xg[0].read_bytes()).hexdigest(),'fixedPreviousQaCommit':os.environ['ORIGINAL_QA'],'baselineEngineProfile':'vLLM default backend auto, disable_any_whitespace=false','liveCommandArguments':argv[argv.index('serve'):]}
    (qa/'Betriebsprofil.json').write_text(json.dumps(evidence,indent=2)+'\n')
    print(json.dumps(evidence,ensure_ascii=False))
