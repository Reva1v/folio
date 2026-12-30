import docx, openpyxl, pptx, zipfile, re, shutil
from docx.shared import Pt,RGBColor,Inches
from PIL import Image
Image.new('RGB',(400,200),(200,120,40)).save('/tmp/p.png')
d=docx.Document(); d.add_heading('Глава 2. Анализ',1)
p=d.add_paragraph('Обычный текст с '); r=p.add_run('жирным'); r.bold=True; r.font.name='Calibri'; p.add_run(' словом и опечаткой: превет.')
d.add_paragraph('Пункт списка',style='List Bullet'); t=d.add_table(2,3); t.style='Table Grid'; t.cell(0,0).text='Ячейка'
d.add_picture('/tmp/p.png',Inches(2)); d.sections[0].header.paragraphs[0].text='Колонтитул'
try: d.add_comment(d.paragraphs[1].runs,text='Проверить',author='Анна',initials='А')
except Exception as e: print('no comment',e)
for i in range(150): d.add_paragraph(('Абзац %d. '%i)+'Съешь ещё этих мягких французских булок, да выпей чаю. '*6)
d.save('/tmp/a0.docx')
# content control, footnote-less: SDT, textbox (wps), equation, fields, theme kept by python-docx
z=zipfile.ZipFile('/tmp/a0.docx'); o=zipfile.ZipFile('/tmp/a.docx','w',zipfile.ZIP_DEFLATED)
W='xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"'
extra='''<w:sdt><w:sdtPr><w:alias w:val="Город"/><w:tag w:val="city"/><w:id w:val="123"/><w:text/></w:sdtPr><w:sdtContent><w:p><w:r><w:t>Киев</w:t></w:r></w:p></w:sdtContent></w:sdt>
<w:p><m:oMathPara xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math"><m:oMath><m:f><m:num><m:r><m:t>a</m:t></m:r></m:num><m:den><m:r><m:t>b</m:t></m:r></m:den></m:f></m:oMath></m:oMathPara></w:p>
<w:p><w:r><mc:AlternateContent xmlns:mc="http://schemas.openxmlformats.org/markup-compatibility/2006"><mc:Choice Requires="wps"><w:drawing><wp:inline xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" distT="0" distB="0" distL="0" distR="0"><wp:extent cx="2000000" cy="600000"/><wp:docPr id="77" name="Textbox 77"/><a:graphic xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:graphicData uri="http://schemas.microsoft.com/office/word/2010/wordprocessingShape"><wps:wsp xmlns:wps="http://schemas.microsoft.com/office/word/2010/wordprocessingShape"><wps:cNvSpPr txBox="1"/><wps:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="2000000" cy="600000"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom><a:ln w="9525"><a:solidFill><a:srgbClr val="FF0000"/></a:solidFill></a:ln></wps:spPr><wps:txbx><w:txbxContent><w:p><w:r><w:t>Надпись</w:t></w:r></w:p></w:txbxContent></wps:txbx><wps:bodyPr/></wps:wsp></a:graphicData></a:graphic></wp:inline></w:drawing></mc:Choice></mc:AlternateContent></w:r></w:p>
<w:p><w:r><w:t xml:space="preserve">До правки </w:t></w:r><w:ins w:id="900" w:author="Анна" w:date="2026-12-01T10:00:00Z"><w:r><w:t>вставлено</w:t></w:r></w:ins><w:del w:id="901" w:author="Анна" w:date="2026-12-01T10:00:00Z"><w:r><w:delText>удалено</w:delText></w:r></w:del></w:p>
<w:p><w:r><w:fldChar w:fldCharType="begin"/></w:r><w:r><w:instrText xml:space="preserve"> PAGE </w:instrText></w:r><w:r><w:fldChar w:fldCharType="separate"/></w:r><w:r><w:t>1</w:t></w:r><w:r><w:fldChar w:fldCharType="end"/></w:r></w:p>'''
for n in z.namelist():
    b=z.read(n)
    if n=='word/document.xml': s=b.decode(); i=s.index('<w:tbl>'); b=(s[:i]+extra+s[i:]).encode()
    o.writestr(n,b)
o.writestr('customXml/item9.xml','<x xmlns="urn:folio">keep me</x>'); o.close()
from openpyxl.chart import BarChart,Reference
from openpyxl.formatting.rule import CellIsRule,DataBarRule
from openpyxl.worksheet.datavalidation import DataValidation
from openpyxl.styles import PatternFill,Font
from openpyxl.comments import Comment
from openpyxl.workbook.defined_name import DefinedName
w=openpyxl.Workbook(); s=w.active; s.title='Расходы'; s.append(['Статья','Янв','Фев','Мар'])
for i in range(1,31): s.append(['Статья %d'%i,1000*i,1100*i,900*i])
s['A33']='Итого'
for c in 'BCD': s[c+'33']='=SUM(%s2:%s31)'%(c,c); s[c+'33'].font=Font(bold=True)
s['E2']='=IF(B2>C2,"да","нет")'; s['E3']='=B2/B40'; s['F2']='=XLOOKUP("Статья 3",A2:A31,B2:B31)'; s['G2']='=LET(x,B2,x*2)'
for r in range(2,34): s['B%d'%r].number_format='#,##0.00 "₴"'
c=BarChart(); c.add_data(Reference(s,min_col=2,min_row=1,max_row=10),titles_from_data=True); s.add_chart(c,'H5')
s.conditional_formatting.add('B2:B31',CellIsRule(operator='greaterThan',formula=['20000'],fill=PatternFill('solid',bgColor='FFC7CE'))); s.conditional_formatting.add('C2:C31',DataBarRule('min',None,'max',None,color='638EC6'))
v=DataValidation(type='list',formula1='"а,б,в"'); s.add_data_validation(v); v.add('A35'); s['A2'].comment=Comment('Проверить','Анна'); s.freeze_panes='B2'; s.auto_filter.ref='A1:D31'
s.column_dimensions['A'].width=30; w.create_sheet('Скрытый').sheet_state='hidden'; w.defined_names['ИТОГ']=DefinedName('ИТОГ',attr_text="'Расходы'!$B$33"); s['A36'].hyperlink='https://example.com'
w.save('/tmp/a.xlsx')
b=openpyxl.Workbook(); s=b.active
for i in range(20000): s.append([i,i*2,i*3,'Строка %d'%i,'=A%d+B%d'%(i+1,i+1)])
b.save('/tmp/big.xlsx')
from pptx import Presentation; from pptx.util import Inches as In; from pptx.chart.data import CategoryChartData; from pptx.enum.chart import XL_CHART_TYPE
p=Presentation(); p.slide_width=In(13.333); p.slide_height=In(7.5)
for i in range(6):
    s=p.slides.add_slide(p.slide_layouts[1]); s.shapes.title.text='Слайд %d'%(i+1); s.placeholders[1].text='Первый пункт\nВторой пункт'; s.notes_slide.notes_text_frame.text='Заметка %d'%(i+1)
s=p.slides[2]; cd=CategoryChartData(); cd.categories=['а','б']; cd.add_series('Ряд',(1,2)); s.shapes.add_chart(XL_CHART_TYPE.COLUMN_CLUSTERED,In(7),In(2),In(5),In(4),cd)
s=p.slides[1]; s.shapes.add_picture('/tmp/p.png',In(8),In(3)); s.shapes.add_table(2,2,In(1),In(5),In(4),In(1)).table.cell(0,0).text='т'
from lxml import etree
for sl in p.slides: sl._element.append(etree.fromstring('<p:transition xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" spd="med"><p:fade/></p:transition>'))
p.save('/tmp/a.pptx')
