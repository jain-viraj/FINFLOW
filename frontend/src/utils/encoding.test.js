import test from 'node:test';
import assert from 'node:assert/strict';
import { readdirSync, readFileSync } from 'node:fs';
import { extname, join, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root=resolve(fileURLToPath(new URL('../../../',import.meta.url)));
const excluded=new Set(['work','outputs','node_modules','target','dist','.git','.idea','.vscode']);
const extensions=new Set(['.js','.jsx','.ts','.tsx','.java','.sql','.yml','.yaml','.json','.md','.html','.css','.xml','.properties','.ps1','.cmd','.txt','.csv','.toml']);
const damaged=/(?:\u00C3[\u0080-\u00BF\u201A\u20AC]|\u00C2[\u0080-\u00BF]|\u00E2[\u0080-\u00BF\u201A\u20AC]|\u00EF\u00BF\u00BD|\uFFFD)/u;

function scan(directory,failures){
  for(const entry of readdirSync(directory,{withFileTypes:true})){
    if(excluded.has(entry.name)||entry.name==='.env'||entry.name.startsWith('.env.')&&entry.name!=='.env.example'||entry.isSymbolicLink())continue;
    const path=join(directory,entry.name);
    if(entry.isDirectory()){if(!entry.name.startsWith('.'))scan(path,failures);continue;}
    if(!extensions.has(extname(entry.name))&&!['.editorconfig','.env.example'].includes(entry.name))continue;
    try{const text=new TextDecoder('utf-8',{fatal:true}).decode(readFileSync(path));if(damaged.test(text))failures.push(relative(root,path)+' contains mojibake');}
    catch{failures.push(relative(root,path)+' is not valid UTF-8');}
  }
}

test('source tree is valid UTF-8 and contains no known mojibake sequences',()=>{
  const failures=[];scan(root,failures);assert.deepEqual(failures,[],failures.join('\n'));
});
